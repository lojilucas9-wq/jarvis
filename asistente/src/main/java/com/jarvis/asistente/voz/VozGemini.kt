package com.jarvis.asistente.voz

import android.content.Context
import android.util.Base64
import com.jarvis.asistente.cerebro.Gemini
import com.jarvis.asistente.util.Claves
import com.jarvis.asistente.util.Registro
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Calendar

/**
 * Voz de Gemini (opcional). Usa la misma clave gratuita de Google AI Studio que el cerebro en la nube.
 *
 * Límite del plan gratuito: unas 10 frases por día (Google lo bajó en noviembre de 2026). Por eso:
 *  - cada frase generada se guarda en el teléfono y no se vuelve a pedir;
 *  - las frases fijas (saludos, despedidas…) se generan de a varias por pedido con «Preparar frases»;
 *  - si se acaba la cuota, no hay internet o tarda más de unos segundos, habla Dave.
 * Lo que se envía a Google es solo el texto que JARVIS va a decir.
 */
object VozGemini {
    const val FRECUENCIA = 24_000
    private val MODELOS = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-2.5-flash-preview-tts")
    /** Voces masculinas de Gemini que mejor le quedan a un mayordomo. */
    val VOCES = listOf(
        "Charon" to "grave e informativa", "Orus" to "firme", "Iapetus" to "clara", "Algieba" to "suave",
        "Sadaltager" to "culta", "Fenrir" to "enérgica")
    private const val ESTILO = "Con voz serena, grave y elegante de mayordomo británico, hablando en español, di exactamente: "
    private val inexistentes = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun elegida(ctx: Context) = prefs(ctx).getString("voz", "dave") == "gemini"
    fun elegir(ctx: Context, gemini: Boolean) = prefs(ctx).edit().putString("voz", if (gemini) "gemini" else "dave").apply()
    fun nombre(ctx: Context) = prefs(ctx).getString("voz_gemini", "Charon") ?: "Charon"
    fun setNombre(ctx: Context, n: String) = prefs(ctx).edit().putString("voz_gemini", n).apply()
    /** Si está apagado, Gemini solo dice las frases ya guardadas y lo nuevo lo dice Dave (no se mezclan a mitad de día). */
    fun tambienNuevas(ctx: Context) = prefs(ctx).getBoolean("voz_gemini_nuevas", true)
    fun setTambienNuevas(ctx: Context, si: Boolean) = prefs(ctx).edit().putBoolean("voz_gemini_nuevas", si).apply()
    fun hayClave(ctx: Context) = Claves.hay(ctx, Gemini.CLAVE)
    fun activa(ctx: Context) = elegida(ctx) && hayClave(ctx)

    /** La cuota diaria se renueva a medianoche de California (las 5 de la mañana en Argentina). */
    fun sinCuota(ctx: Context) = System.currentTimeMillis() < prefs(ctx).getLong("voz_gemini_agotada", 0)
    private fun marcarSinCuota(ctx: Context) {
        val c = Calendar.getInstance(java.util.TimeZone.getTimeZone("America/Los_Angeles")).apply {
            add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 1); set(Calendar.SECOND, 0)
        }
        prefs(ctx).edit().putLong("voz_gemini_agotada", c.timeInMillis).apply()
        Registro.anotar(ctx, "Voz", "Gemini: se terminó la cuota gratuita del día; hasta que se renueve habla Dave")
    }

    private fun carpeta(ctx: Context) = File(ctx.filesDir, "voz_gemini/${nombre(ctx)}").apply { mkdirs() }
    private fun archivo(ctx: Context, texto: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(texto.trim().toByteArray()).joinToString("") { "%02x".format(it) }
        return File(carpeta(ctx), "$h.pcm")
    }
    fun guardadas(ctx: Context) = carpeta(ctx).listFiles { f -> f.name.endsWith(".pcm") }?.size ?: 0
    fun borrarGuardadas(ctx: Context) { File(ctx.filesDir, "voz_gemini").deleteRecursively() }

    fun enCache(ctx: Context, texto: String): ShortArray? {
        val f = archivo(ctx, texto)
        if (!f.exists()) return null
        val b = f.readBytes()
        val s = ShortArray(b.size / 2)
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s)
        return s
    }

    private fun guardar(ctx: Context, texto: String, pcm: ShortArray) {
        val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(pcm)
        val f = archivo(ctx, texto); val tmp = File(f.path + ".tmp")
        tmp.writeBytes(bb.array()); tmp.renameTo(f)
    }

    /** Genera una frase nueva (y la guarda). null si no se puede a tiempo; nunca lanza. */
    fun generar(ctx: Context, texto: String, plazoMs: Int): ShortArray? {
        if (sinCuota(ctx) || !Gemini.conInternet(ctx)) return null
        return try {
            val pcm = pedir(ctx, ESTILO + texto, plazoMs)
            guardar(ctx, texto, recortar(pcm)); enCache(ctx, texto)
        } catch (e: Exception) {
            Registro.anotar(ctx, "Voz", "Gemini no habló (${e.message}); uso Dave"); null
        }
    }

    /**
     * Genera de a 8 las frases fijas que falten, en un solo pedido cada tanda: se le pide que las lea
     * separadas por pausas largas y el audio se corta en esos silencios. Devuelve cuántas quedaron guardadas.
     */
    fun prepararFijas(ctx: Context, frases: List<String>, progreso: (String) -> Unit): Int {
        val faltan = frases.distinct().filter { !archivo(ctx, it).exists() }
        var hechas = frases.size - faltan.size
        for (tanda in faltan.chunked(8)) {
            if (sinCuota(ctx)) { progreso("Se terminó la cuota de hoy; mañana se completa."); break }
            progreso("Preparando frases: $hechas de ${frases.size}…")
            try {
                val pedido = "Con voz serena, grave y elegante de mayordomo británico, en español, lee estas ${tanda.size} frases " +
                    "en orden, una por línea, dejando una pausa larga de dos segundos entre cada una. No agregues nada más.\n\n" +
                    tanda.joinToString("\n")
                val partes = cortarEnSilencios(pedir(ctx, pedido, 60_000))
                if (partes.size == tanda.size) {
                    tanda.zip(partes).forEach { (t, p) -> guardar(ctx, t, p) }
                    hechas += tanda.size
                } else {
                    Registro.anotar(ctx, "Voz", "Gemini: tanda descartada (${partes.size} cortes para ${tanda.size} frases)")
                }
            } catch (e: Exception) {
                Registro.anotar(ctx, "Voz", "Gemini: error al preparar frases (${e.message})")
                if (e is Codigo && e.codigo == 429) break
            }
        }
        progreso("Listo: $hechas de ${frases.size} frases con la voz de Gemini.")
        return hechas
    }

    class Codigo(val codigo: Int) : IOException("HTTP $codigo")

    private fun pedir(ctx: Context, texto: String, plazoMs: Int): ShortArray {
        val clave = Claves.leer(ctx, Gemini.CLAVE) ?: throw IOException("sin clave")
        val cuerpo = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", texto)))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                    .put("prebuiltVoiceConfig", JSONObject().put("voiceName", nombre(ctx))))))
            .toString()
        var ultimo: Exception? = null
        for (m in MODELOS) {
            if (m in inexistentes) continue
            try { return post(m, clave, cuerpo, plazoMs) }
            catch (e: Codigo) {
                ultimo = e
                when (e.codigo) {
                    404 -> inexistentes += m
                    429 -> { marcarSinCuota(ctx); throw e }
                    else -> throw e
                }
            }
        }
        throw ultimo ?: IOException("sin modelos de voz")
    }

    private fun post(modelo: String, clave: String, cuerpo: String, plazoMs: Int): ShortArray {
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$modelo:generateContent").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = minOf(3000, plazoMs); c.readTimeout = plazoMs
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("x-goog-api-key", clave)
        try {
            c.outputStream.use { it.write(cuerpo.toByteArray()) }
            if (c.responseCode != 200) throw Codigo(c.responseCode)
            val r = JSONObject(c.inputStream.bufferedReader().readText())
            val partes = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            val datos = (0 until partes.length()).map { partes.getJSONObject(it) }
                .firstNotNullOfOrNull { it.optJSONObject("inlineData")?.optString("data")?.takeIf { d -> d.isNotEmpty() } }
                ?: throw IOException("respuesta sin audio")
            val b = Base64.decode(datos, Base64.DEFAULT)
            val s = ShortArray(b.size / 2)
            ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s)
            return s
        } finally { c.disconnect() }
    }

    // ---------------------------------------------------------------- silencios

    private const val VENTANA = FRECUENCIA / 50 // 20 ms
    private fun fuerte(pcm: ShortArray, i: Int): Boolean {
        var suma = 0L; val fin = minOf(pcm.size, i + VENTANA)
        for (k in i until fin) suma += kotlin.math.abs(pcm[k].toInt())
        return fin > i && suma / (fin - i) > 400
    }

    /** Quita el silencio del principio y del final (deja 80 ms). */
    fun recortar(pcm: ShortArray): ShortArray {
        var a = 0; while (a < pcm.size && !fuerte(pcm, a)) a += VENTANA
        var b = pcm.size; while (b > a && !fuerte(pcm, maxOf(0, b - VENTANA))) b -= VENTANA
        val m = FRECUENCIA * 8 / 100
        return pcm.copyOfRange(maxOf(0, a - m), minOf(pcm.size, b + m))
    }

    /** Corta en los silencios de más de 0,8 s. */
    fun cortarEnSilencios(pcm: ShortArray): List<ShortArray> {
        val partes = mutableListOf<ShortArray>()
        var inicio = -1; var silencio = 0; var i = 0
        val minimo = FRECUENCIA * 8 / 10
        while (i < pcm.size) {
            if (fuerte(pcm, i)) { if (inicio < 0) inicio = i; silencio = 0 }
            else if (inicio >= 0) {
                silencio += VENTANA
                if (silencio >= minimo) { partes += recortar(pcm.copyOfRange(inicio, i)); inicio = -1; silencio = 0 }
            }
            i += VENTANA
        }
        if (inicio >= 0) partes += recortar(pcm.copyOfRange(inicio, pcm.size))
        // Ruiditos sueltos (menos de 0,3 s) no cuentan como frase.
        return partes.filter { it.size > FRECUENCIA * 3 / 10 }
    }
}
