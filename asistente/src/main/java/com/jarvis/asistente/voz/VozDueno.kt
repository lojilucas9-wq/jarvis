package com.jarvis.asistente.voz

import android.content.Context
import com.jarvis.asistente.util.Registro
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.sqrt

/**
 * Reconoce si quien habla es el señor (modelo TitaNet, sin internet). Del registro no se guarda audio:
 * solo una «huella» numérica en la memoria privada de la app.
 *
 * Es comodidad, no una cerradura: una grabación de su voz puede engañarlo, y con mucho ruido o la voz
 * tomada puede no reconocerlo.
 */
object VozDueno {
    enum class Sensibilidad(val titulo: String, val ajuste: Float) {
        FLEXIBLE("Flexible (si no lo reconoce a usted)", -0.06f), NORMAL("Normal", 0f), ESTRICTA("Estricta (si acepta a otros)", 0.06f)
    }

    /** SI: es él. NO: es otra persona. DUDA: no alcanza para decidir con lo que se oyó. */
    enum class Quien { SI, DUDA, NO }
    class Resultado(val quien: Quien, val parecido: Float?)

    // Umbrales medidos con 91 personas diciendo una sola palabra (Speech Commands, «Marvin»): entre personas
    // distintas el parecido queda bajo 0,40 el 99 % de las veces; la misma persona ronda 0,75 (0,48 con ruido).
    private const val UMBRAL_NO = 0.28f
    private const val UMBRAL_SI_MIN = 0.36f
    private const val UMBRAL_SI_MAX = 0.42f
    private const val UMBRAL_ORDEN = 0.33f
    /** Con menos voz que esto (un «sí», un «pará») el parecido no es confiable. */
    private const val VOZ_MINIMA = (0.45 * Recorte.FREC).toInt()
    private const val PARTE = "Voz"

    private class Perfil(val palabra: FloatArray, val frases: FloatArray, val umbralSi: Float)

    private var perfil: Perfil? = null
    private var extractor: SpeakerEmbeddingExtractor? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private fun archivo(ctx: Context) = File(ctx.filesDir, "voz_dueno.json")

    fun registrada(ctx: Context) = archivo(ctx).exists()
    fun activa(ctx: Context) = registrada(ctx) && prefs(ctx).getBoolean("solo_mi_voz", false)
    fun activar(ctx: Context, si: Boolean) = prefs(ctx).edit().putBoolean("solo_mi_voz", si).apply()

    /**
     * true si el reconocedor del teléfono acepta el audio que le pasa JARVIS (se prueba al registrar la voz).
     * Sin eso, JARVIS no puede saber quién dijo una orden, solo quién dijo «Jarvis».
     */
    fun revisaOrdenes(ctx: Context) = prefs(ctx).getBoolean("voz_audio_propio", false)
    fun setRevisaOrdenes(ctx: Context, si: Boolean) = prefs(ctx).edit().putBoolean("voz_audio_propio", si).apply()

    fun sensibilidad(ctx: Context) = try { Sensibilidad.valueOf(prefs(ctx).getString("voz_sensibilidad", "NORMAL")!!) } catch (_: Exception) { Sensibilidad.NORMAL }
    fun setSensibilidad(ctx: Context, s: Sensibilidad) = prefs(ctx).edit().putString("voz_sensibilidad", s.name).apply()

    @Synchronized
    fun borrar(ctx: Context) { archivo(ctx).delete(); perfil = null; activar(ctx, false) }

    /** ¿Quién dijo «Jarvis»? */
    fun quienLlamo(ctx: Context, audio: ShortArray): Resultado {
        val p = leer(ctx) ?: return Resultado(Quien.DUDA, null)
        val h = huella(ctx, audio) ?: return Resultado(Quien.DUDA, null)
        val s = coseno(p.palabra, h)
        val aj = sensibilidad(ctx).ajuste
        return Resultado(when {
            s >= p.umbralSi + aj -> Quien.SI
            s < UMBRAL_NO + aj -> Quien.NO
            // Zona dudosa: se decide con la orden, que es más larga. Si no se puede revisar, se decide acá.
            revisaOrdenes(ctx) -> Quien.DUDA
            s >= (p.umbralSi + UMBRAL_NO) / 2 + aj -> Quien.SI
            else -> Quien.NO
        }, s)
    }

    /** ¿Quién dijo esta orden? DUDA si fue demasiado corta para saberlo. */
    fun quienOrdeno(ctx: Context, audio: ShortArray): Resultado {
        val p = leer(ctx) ?: return Resultado(Quien.DUDA, null)
        val h = huella(ctx, audio) ?: return Resultado(Quien.DUDA, null)
        val s = coseno(p.frases, h)
        return Resultado(if (s >= UMBRAL_ORDEN + sensibilidad(ctx).ajuste) Quien.SI else Quien.NO, s)
    }

    /** ¿Tiene voz suficiente para compararla? */
    fun alcanza(audio: ShortArray) = Recorte.soloVoz(audio).size >= VOZ_MINIMA

    /** Huella de voz de un audio de 16 kHz, o null si hay muy poca voz o el modelo falla. */
    @Synchronized
    fun huella(ctx: Context, audio: ShortArray): FloatArray? {
        val voz = Recorte.soloVoz(audio)
        if (voz.size < VOZ_MINIMA) return null
        return try {
            val ex = extractor ?: SpeakerEmbeddingExtractor(ctx.assets,
                SpeakerEmbeddingExtractorConfig(model = "voz/hablante.onnx", numThreads = 2, debug = false, provider = "cpu")).also { extractor = it }
            val s = ex.createStream()
            try {
                s.acceptWaveform(voz, Recorte.FREC); s.inputFinished()
                normalizar(ex.compute(s))
            } finally { s.release() }
        } catch (e: Throwable) {
            Registro.anotar(ctx, PARTE, "ERROR al reconocer la voz: ${e.javaClass.simpleName}: ${e.message}"); null
        }
    }

    /**
     * Arma la huella con las grabaciones del registro. Devuelve null si salió bien o el motivo si no.
     * Descarta las tomas que no se parecen al resto (un ruido, otra persona).
     */
    fun registrar(ctx: Context, palabras: List<ShortArray>, frases: List<ShortArray>): String? {
        val hp = palabras.mapNotNull { huella(ctx, it) }
        val hf = frases.mapNotNull { huella(ctx, it) }
        if (hp.size < 5 || hf.size < 2) return "Se oyó muy poca voz. Pruebe en un lugar más silencioso y cerca del teléfono."
        val buenas = hp.filterIndexed { i, h -> coseno(centro(hp.filterIndexed { j, _ -> j != i }), h) >= 0.40f }
        if (buenas.size < hp.size - 2) return "Las grabaciones no se parecen entre sí. Repita el registro sin ruido y sin otras voces cerca."
        val propios = buenas.mapIndexed { i, h -> coseno(centro(buenas.filterIndexed { j, _ -> j != i }), h) }
        val umbral = (propios.min() - 0.05f).coerceIn(UMBRAL_SI_MIN, UMBRAL_SI_MAX)
        val p = Perfil(centro(buenas), centro(hf), umbral)
        synchronized(this) {
            archivo(ctx).writeText(JSONObject().put("palabra", lista(p.palabra)).put("frases", lista(p.frases)).put("umbral", umbral.toDouble()).toString())
            perfil = p
        }
        Registro.anotar(ctx, PARTE, "Voz registrada: ${buenas.size} de ${palabras.size} tomas, parecido propio ${"%.2f".format(propios.average())} (mínimo ${"%.2f".format(propios.min())})")
        return null
    }

    @Synchronized
    fun liberar() { extractor?.release(); extractor = null }

    @Synchronized
    private fun leer(ctx: Context): Perfil? = perfil ?: try {
        val j = JSONObject(archivo(ctx).readText())
        Perfil(vector(j.getJSONArray("palabra")), vector(j.getJSONArray("frases")), j.getDouble("umbral").toFloat()).also { perfil = it }
    } catch (e: Exception) { Registro.anotar(ctx, PARTE, "ERROR al leer la voz registrada: ${e.javaClass.simpleName}"); null }

    private fun lista(v: FloatArray) = JSONArray().apply { v.forEach { put(it.toDouble()) } }
    private fun vector(a: JSONArray) = FloatArray(a.length()) { a.getDouble(it).toFloat() }
    private fun coseno(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }
    private fun normalizar(v: FloatArray): FloatArray { val n = sqrt(coseno(v, v)); return if (n > 0f) FloatArray(v.size) { v[it] / n } else v }
    private fun centro(l: List<FloatArray>) = normalizar(FloatArray(l[0].size) { i -> l.sumOf { it[i].toDouble() }.toFloat() })
}
