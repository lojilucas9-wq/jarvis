package com.jarvis.pruebas.bloque2

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Audio mono en float [-1, 1]. */
class Audio(val muestras: FloatArray, val frecuencia: Int)

class ErrorVoz(msg: String, val codigo: Int = 0) : Exception(msg)

object Voces {

    // ------------------------------------------------------------------ reproducción
    fun reproducir(a: Audio) {
        val pcm = ShortArray(a.muestras.size) { (a.muestras[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(a.frecuencia).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        t.write(pcm, 0, pcm.size)
        t.play()
        Thread.sleep(pcm.size * 1000L / a.frecuencia + 300)
        t.stop(); t.release()
    }

    fun desdeWavOPcm(b: ByteArray, frecuenciaPcm: Int = 24000): Audio {
        if (b.size > 44 && String(b, 0, 4) == "RIFF") {
            val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 12
            var fr = frecuenciaPcm
            while (pos + 8 <= b.size) {
                val idc = String(b, pos, 4); val tam = bb.getInt(pos + 4)
                if (idc == "fmt ") fr = bb.getInt(pos + 12)
                if (idc == "data") {
                    val fin = if (tam <= 0 || pos + 8 + tam > b.size) b.size else pos + 8 + tam
                    return pcm16(b, pos + 8, fin, fr)
                }
                pos += 8 + tam + (tam and 1)
            }
            throw ErrorVoz("WAV sin datos")
        }
        return pcm16(b, 0, b.size, frecuenciaPcm)
    }

    private fun pcm16(b: ByteArray, ini: Int, fin: Int, fr: Int): Audio {
        val n = (fin - ini) / 2
        val bb = ByteBuffer.wrap(b, ini, n * 2).order(ByteOrder.LITTLE_ENDIAN)
        return Audio(FloatArray(n) { bb.short / 32768f }, fr)
    }

    // ------------------------------------------------------------------ HTTP
    private fun post(url: String, cabeceras: Map<String, String>, cuerpo: ByteArray): Pair<String?, ByteArray> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 20000; c.readTimeout = 60000
        cabeceras.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(cuerpo) }
        val code = c.responseCode
        if (code !in 200..299) {
            val err = (c.errorStream?.bufferedReader()?.use { it.readText() } ?: "").take(300)
            // El mensaje de error del servidor nunca contiene la clave; aun así se recorta.
            throw ErrorVoz("HTTP $code ${resumirError(err)}", code)
        }
        return c.contentType to c.inputStream.use { it.readBytes() }
    }

    private fun resumirError(s: String) = try {
        JSONObject(s).optJSONObject("error")?.optString("message")?.take(160) ?: s.take(160)
    } catch (e: Exception) { s.take(160) }

    // ------------------------------------------------------------------ Azure
    fun azure(clave: String, region: String, voz: String, texto: String): Audio {
        val esc = texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val interior = if (voz.contains("Multilingual")) "<lang xml:lang=\"es-ES\">$esc</lang>" else esc
        val ssml = "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"es-ES\">" +
            "<voice name=\"$voz\">$interior</voice></speak>"
        val (_, b) = post("https://${region.trim()}.tts.speech.microsoft.com/cognitiveservices/v1", mapOf(
            "Ocp-Apim-Subscription-Key" to clave,
            "Content-Type" to "application/ssml+xml",
            "X-Microsoft-OutputFormat" to "riff-24khz-16bit-mono-pcm",
            "User-Agent" to "jarvis-pruebas"), ssml.toByteArray())
        return desdeWavOPcm(b)
    }

    // ------------------------------------------------------------------ Gemini
    /** Prueba primero la API de interacciones y, si no está disponible, generateContent. Devuelve audio y modelo usado. */
    fun gemini(clave: String, voz: String, texto: String, modelos: List<String>): Pair<Audio, String> {
        var ultimo: ErrorVoz? = null
        for (m in modelos) {
            for (via in listOf("interactions", "generateContent")) {
                try { return (if (via == "interactions") geminiInteractions(clave, m, voz, texto) else geminiGenerate(clave, m, voz, texto)) to "$m ($via)" }
                catch (e: ErrorVoz) {
                    ultimo = e
                    if (e.codigo == 429 || e.codigo == 401 || e.codigo == 403) throw e // cuota o clave: no insistir
                }
            }
        }
        throw ultimo ?: ErrorVoz("sin modelos")
    }

    private fun geminiInteractions(clave: String, modelo: String, voz: String, texto: String): Audio {
        val cuerpo = JSONObject()
            .put("model", modelo)
            .put("input", JSONArray().put(JSONObject().put("type", "user_input")
                .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", texto)))))
            .put("response_format", JSONObject().put("type", "audio"))
            .put("generation_config", JSONObject().put("speech_config", JSONArray().put(JSONObject().put("voice", voz))))
        val (tipo, b) = post("https://generativelanguage.googleapis.com/v1beta/interactions",
            mapOf("x-goog-api-key" to clave, "Content-Type" to "application/json"), cuerpo.toString().toByteArray())
        return extraerAudio(tipo, b)
    }

    private fun geminiGenerate(clave: String, modelo: String, voz: String, texto: String): Audio {
        val cuerpo = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", texto)))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                    .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voz)))))
        val (tipo, b) = post("https://generativelanguage.googleapis.com/v1beta/models/$modelo:generateContent",
            mapOf("x-goog-api-key" to clave, "Content-Type" to "application/json"), cuerpo.toString().toByteArray())
        return extraerAudio(tipo, b)
    }

    /** Acepta audio directo o JSON con el audio en base64 en cualquier campo "data". */
    private fun extraerAudio(tipo: String?, b: ByteArray): Audio {
        if (tipo != null && tipo.startsWith("audio")) return desdeWavOPcm(b)
        val texto = String(b)
        val datos = buscarBase64(JSONObject(texto)) ?: throw ErrorVoz("respuesta sin audio: ${texto.take(120)}")
        return desdeWavOPcm(Base64.decode(datos, Base64.DEFAULT))
    }

    private fun buscarBase64(o: Any?): String? = when (o) {
        is JSONObject -> {
            var r: String? = null
            for (k in o.keys()) {
                val v = o.opt(k)
                if ((k == "data" || k == "audio") && v is String && v.length > 1000) { r = v; break }
                r = buscarBase64(v); if (r != null) break
            }
            r
        }
        is JSONArray -> (0 until o.length()).asSequence().map { buscarBase64(o.opt(it)) }.firstOrNull { it != null }
        else -> null
    }

    // ------------------------------------------------------------------ voces locales (sherpa-onnx)
    const val URL_MODELOS = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"

    fun carpeta(ctx: Context, paquete: String) = File(ctx.filesDir, "voces/$paquete")
    fun instalada(ctx: Context, paquete: String) = File(carpeta(ctx, paquete), ".listo").exists()

    fun instalar(ctx: Context, paquete: String, progreso: (String) -> Unit) {
        val base = File(ctx.filesDir, "voces").apply { mkdirs() }
        val tar = File(base, "$paquete.tar.bz2")
        com.jarvis.pruebas.util.Descargas.bajar(URL_MODELOS + "$paquete.tar.bz2", tar) { l, t ->
            progreso("Descargando $paquete: ${l / 1_000_000} de ${if (t > 0) t / 1_000_000 else "?"} MB")
        }
        progreso("Descomprimiendo $paquete…")
        TarArchiveInputStream(BZip2CompressorInputStream(tar.inputStream().buffered(1 shl 16))).use { tin ->
            while (true) {
                val e = tin.nextEntry ?: break
                val f = File(base, e.name)
                if (!f.canonicalPath.startsWith(base.canonicalPath + File.separator)) continue
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); FileOutputStream(f).use { tin.copyTo(it) } }
            }
        }
        tar.delete()
        File(carpeta(ctx, paquete), ".listo").writeText("ok")
    }

    fun borrarLocales(ctx: Context) { File(ctx.filesDir, "voces").deleteRecursively() }

    private val motores = HashMap<String, OfflineTts>()

    fun local(ctx: Context, paquete: String, hablante: Int, texto: String): Audio {
        val tts = motores.getOrPut(paquete) {
            val d = carpeta(ctx, paquete)
            val modelo = d.listFiles { f -> f.name.endsWith(".onnx") }?.firstOrNull()?.absolutePath
                ?: throw ErrorVoz("no encuentro el modelo en $paquete")
            val tokens = File(d, "tokens.txt").absolutePath
            val espeak = File(d, "espeak-ng-data").absolutePath
            val mc = if (paquete.startsWith("kokoro")) {
                val lex = d.listFiles { f -> f.name.startsWith("lexicon") && f.name.endsWith(".txt") }
                    ?.joinToString(",") { it.absolutePath } ?: ""
                OfflineTtsModelConfig(kokoro = OfflineTtsKokoroModelConfig(model = modelo,
                    voices = File(d, "voices.bin").absolutePath, tokens = tokens, dataDir = espeak, lexicon = lex, lang = "es"),
                    numThreads = 4)
            } else {
                OfflineTtsModelConfig(vits = OfflineTtsVitsModelConfig(model = modelo, tokens = tokens, dataDir = espeak), numThreads = 4)
            }
            OfflineTts(null, OfflineTtsConfig(model = mc))
        }
        val g = tts.generate(texto, sid = hablante, speed = 1.0f)
        return Audio(g.samples, g.sampleRate)
    }
}
