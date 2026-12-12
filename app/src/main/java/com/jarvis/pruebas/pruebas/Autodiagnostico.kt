package com.jarvis.pruebas.pruebas

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Autodiagnóstico del detector: el propio teléfono genera «Hey Jarvis» con su voz (TTS en inglés),
 * se pasa el audio al detector sin usar el micrófono y se mide la puntuación máxima.
 * Si la puntuación supera 0,5, el detector funciona y el problema estaría en el micrófono o en cómo se dice.
 * Nota: la lógica de DetectorPalabra se comparó con la implementación de referencia de openWakeWord (diferencia 0,0).
 */
object Autodiagnostico {

    /** Devuelve una lista de (frase, velocidad, puntuación máxima). Llamar fuera del hilo principal. */
    fun ejecutar(ctx: Context, modelo: String = DetectorPalabra.MODELO_HEY, informar: (String) -> Unit): List<Triple<String, Float, Float>> {
        val listo = CountDownLatch(1)
        var estado = TextToSpeech.ERROR
        val tts = TextToSpeech(ctx) { s -> estado = s; listo.countDown() }
        listo.await(15, TimeUnit.SECONDS)
        if (estado != TextToSpeech.SUCCESS) throw RuntimeException("El motor de voz del teléfono no arrancó")
        val r = tts.setLanguage(Locale.US)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.shutdown(); throw RuntimeException("El motor de voz no tiene inglés instalado")
        }
        val casos = listOf("Hey Jarvis" to 1.0f, "Hey Jarvis" to 0.8f, "Hey, Jarvis!" to 1.2f, "Jarvis" to 1.0f, "Buenos días" to 1.0f)
        val res = mutableListOf<Triple<String, Float, Float>>()
        try {
            for ((i, caso) in casos.withIndex()) {
                val (frase, vel) = caso
                informar("Autodiagnóstico ${i + 1}/${casos.size}: «$frase»…")
                tts.setSpeechRate(vel)
                val wav = File(ctx.cacheDir, "auto_$i.wav")
                sintetizar(tts, frase, wav)
                val audio = leerWav16k(wav)
                val max = puntuar(ctx, audio, modelo)
                res.add(Triple(frase, vel, max))
                wav.delete()
            }
        } finally { tts.shutdown() }
        return res
    }

    private fun sintetizar(tts: TextToSpeech, frase: String, destino: File) {
        val hecho = CountDownLatch(1)
        var error: String? = null
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { hecho.countDown() }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { error = "error del motor de voz"; hecho.countDown() }
        })
        val rc = tts.synthesizeToFile(frase, null, destino, "auto")
        if (rc != TextToSpeech.SUCCESS) throw RuntimeException("synthesizeToFile devolvió $rc")
        if (!hecho.await(20, TimeUnit.SECONDS)) throw RuntimeException("El motor de voz tardó demasiado")
        error?.let { throw RuntimeException(it) }
    }

    /** Lee un WAV PCM de 16 bits, lo pasa a mono y lo remuestrea a 16 kHz. */
    private fun leerWav16k(f: File): ShortArray {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var tasa = 0; var canales = 1; var bits = 16
        var datos: ShortArray? = null
        b.position(12)
        while (b.remaining() >= 8) {
            val idb = ByteArray(4); b.get(idb)
            val tam = b.int
            val chunk = String(idb, Charsets.US_ASCII)
            if (chunk == "fmt ") {
                val ini = b.position()
                b.short; canales = b.short.toInt(); tasa = b.int; b.int; b.short; bits = b.short.toInt()
                b.position(ini + tam)
            } else if (chunk == "data") {
                val n = minOf(tam, b.remaining()) / 2
                datos = ShortArray(n) { b.short }
                break
            } else {
                b.position(minOf(b.limit(), b.position() + tam + (tam and 1)))
            }
        }
        val d = datos ?: throw RuntimeException("WAV sin datos")
        if (bits != 16 || tasa <= 0) throw RuntimeException("Formato WAV no soportado ($bits bits, $tasa Hz)")
        val mono = if (canales == 1) d else ShortArray(d.size / canales) { i -> d[i * canales] }
        if (tasa == 16000) return mono
        val n = (mono.size.toLong() * 16000 / tasa).toInt()
        return ShortArray(n) { i ->
            val pos = i.toDouble() * tasa / 16000
            val j = pos.toInt()
            val frac = pos - j
            val a = mono[minOf(j, mono.size - 1)]
            val c = mono[minOf(j + 1, mono.size - 1)]
            (a + (c - a) * frac).toInt().toShort()
        }
    }

    private fun puntuar(ctx: Context, voz: ShortArray, modelo: String): Float {
        val silencio = ShortArray(16000)
        val audio = silencio + voz + silencio + silencio
        var max = 0f
        DetectorPalabra(ctx, modelo).use { det ->
            var i = 0
            while (i + DetectorPalabra.BLOQUE <= audio.size) {
                val s = det.procesar(audio.copyOfRange(i, i + DetectorPalabra.BLOQUE))
                if (s > max) max = s
                i += DetectorPalabra.BLOQUE
            }
        }
        return max
    }
}
