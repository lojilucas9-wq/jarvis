package com.jarvis.asistente.voz

import android.content.Context
import android.net.Uri
import com.jarvis.asistente.ordenes.Acciones
import com.jarvis.asistente.ordenes.Frases
import com.jarvis.asistente.util.Registro
import org.json.JSONArray
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Voz propia del señor, clonada en Google Colab a partir de sus grabaciones (Chatterbox Multilingual).
 * El cuaderno devuelve un paquete ZIP con una grabación por frase; aquí se importa y queda solo en la
 * memoria interna de la app. Las frases que no están en el paquete las dice Gemini o Dave.
 */
object VozPropia {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun elegida(ctx: Context) = prefs(ctx).getBoolean("voz_propia", false)
    fun elegir(ctx: Context, si: Boolean) = prefs(ctx).edit().putBoolean("voz_propia", si).apply()
    fun activa(ctx: Context) = elegida(ctx) && cantidad(ctx) > 0

    /** Voz Piper entrenada con el timbre del señor (para todo lo que no está grabado). */
    fun dirPiper(ctx: Context) = File(ctx.filesDir, "voz_piper").apply { mkdirs() }
    fun hayPiper(ctx: Context) = File(dirPiper(ctx), "tokens.txt").exists() && (dirPiper(ctx).listFiles { f -> f.name.endsWith(".onnx") }?.isNotEmpty() == true)
    fun piperElegida(ctx: Context) = prefs(ctx).getBoolean("voz_piper_propia", false)
    fun elegirPiper(ctx: Context, si: Boolean) = prefs(ctx).edit().putBoolean("voz_piper_propia", si).apply()
    fun piperActiva(ctx: Context) = piperElegida(ctx) && hayPiper(ctx) &&
        com.jarvis.asistente.modelos.Modelos.instalado(ctx, com.jarvis.asistente.modelos.Modelos.Modelo.VOZ_DAVE)
    fun borrarPiper(ctx: Context) { dirPiper(ctx).deleteRecursively(); elegirPiper(ctx, false) }

    private fun carpeta(ctx: Context) = File(ctx.filesDir, "voz_propia").apply { mkdirs() }
    private fun clave(texto: String) =
        MessageDigest.getInstance("SHA-1").digest(texto.trim().toByteArray()).joinToString("") { "%02x".format(it) }
    fun cantidad(ctx: Context) = prefs(ctx).getInt("voz_propia_n", 0)
    private fun contar(ctx: Context) = prefs(ctx).edit().putInt("voz_propia_n", carpeta(ctx).listFiles { f -> f.name.endsWith(".wav") }?.size ?: 0).apply()
    fun borrar(ctx: Context) { carpeta(ctx).deleteRecursively(); contar(ctx) }

    /** Audio guardado de [texto]: muestras y frecuencia; null si no está. */
    fun audio(ctx: Context, texto: String): Pair<ShortArray, Int>? {
        val f = File(carpeta(ctx), clave(texto) + ".wav")
        return if (f.exists()) try { leerWav(f.readBytes()) } catch (_: Exception) { null } else null
    }

    /** Si la frase entera no está, prueba oración por oración («Buenos días, señor. Son las 7.»). */
    fun partes(ctx: Context, texto: String): List<Pair<ShortArray, Int>>? {
        audio(ctx, texto)?.let { return listOf(it) }
        val oraciones = texto.trim().split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        if (oraciones.size < 2) return null
        return oraciones.map { audio(ctx, it) ?: return null }
    }

    /**
     * Todas las frases que conviene grabar con la voz propia, en orden de prioridad: fijas, saludos,
     * batería y todas las horas. Va dentro del ZIP de grabaciones para que el cuaderno las genere.
     */
    fun frasesParaGenerar(): List<String> {
        val l = mutableListOf<String>()
        l += Habla.SALUDOS + Frases.SALUDOS_DEL_MOMENTO + Frases.FIJAS +
            listOf("Señor, es su alarma de respaldo.", "Temporizador listo, señor.", "Eso todavía no lo tengo permitido, señor.",
                "No encontré esa aplicación, señor.", "La lista está vacía, señor.", "Lista vaciada, señor.")
        for (n in 0..100) { l += Acciones.bateria(n, false); l += Acciones.bateria(n, true) }
        for (h in 0..23) for (m in 0..59) l += Acciones.hora(h, m)
        // Al despertar: «Son las 7 y media de la mañana.» (sin «señor», va después del saludo).
        for (h in 4..11) for (m in 0..59) l += "Son ${Acciones.horaHablada(h, m)}."
        return l.distinct()
    }

    /**
     * Importa un paquete del cuaderno: frases (frases.json + wav) o la voz Piper entrenada (.onnx + tokens.txt).
     * Devuelve el mensaje para el señor.
     */
    fun importar(ctx: Context, uri: Uri, progreso: (String) -> Unit): String {
        val dir = carpeta(ctx)
        val tmp = File(ctx.cacheDir, "voz_import").apply { deleteRecursively(); mkdirs() }
        var indice: JSONArray? = null
        var onnx: File? = null; var tokens: File? = null
        ctx.contentResolver.openInputStream(uri).use { ins ->
            ZipInputStream(ins!!.buffered()).use { z ->
                var n = 0
                while (true) {
                    val e = z.nextEntry ?: break
                    val nombre = e.name.substringAfterLast('/')
                    if (e.isDirectory || nombre.isEmpty() || nombre.contains("..")) continue
                    when {
                        nombre == "frases.json" -> indice = JSONArray(z.readBytes().toString(Charsets.UTF_8))
                        nombre.endsWith(".onnx") -> { onnx = File(tmp, nombre); onnx!!.outputStream().use { z.copyTo(it) } }
                        nombre == "tokens.txt" -> { tokens = File(tmp, nombre); tokens!!.outputStream().use { z.copyTo(it) } }
                        nombre.endsWith(".wav") -> { File(tmp, nombre).outputStream().use { z.copyTo(it) }; if (++n % 100 == 0) progreso("Leyendo: $n grabaciones…") }
                    }
                }
            }
        }
        val m = onnx; val tk = tokens
        if (m != null && tk != null) {
            val d = dirPiper(ctx); d.deleteRecursively(); d.mkdirs()
            m.copyTo(File(d, "jarvis_propia.onnx")); tk.copyTo(File(d, "tokens.txt"))
            tmp.deleteRecursively()
            elegirPiper(ctx, true)
            Registro.anotar(ctx, "Voz", "Voz Piper propia importada (${File(d, "jarvis_propia.onnx").length() / 1_000_000} MB)")
            return if (com.jarvis.asistente.modelos.Modelos.instalado(ctx, com.jarvis.asistente.modelos.Modelos.Modelo.VOZ_DAVE))
                "Listo: su voz Piper ya dice todo lo que no está grabado."
            else "Importada, pero necesita tener Dave descargado (usa sus datos de pronunciación)."
        }
        val idx = indice ?: throw IllegalArgumentException("El ZIP no trae frases.json ni una voz .onnx: ¿es un paquete del cuaderno?")
        var ok = 0
        for (i in 0 until idx.length()) {
            val o = idx.getJSONObject(i)
            val f = File(tmp, o.getString("archivo").substringAfterLast('/'))
            if (!f.exists()) continue
            f.copyTo(File(dir, clave(o.getString("texto")) + ".wav"), overwrite = true); ok++
        }
        tmp.deleteRecursively()
        contar(ctx)
        Registro.anotar(ctx, "Voz", "Voz propia importada: $ok frases")
        elegir(ctx, true)
        return "Listo: $ok frases con su voz. JARVIS ya las usa."
    }

    /** Lee un WAV PCM de 16 bits mono (busca los bloques «fmt » y «data»). */
    fun leerWav(b: ByteArray): Pair<ShortArray, Int> {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        var p = 12; var frecuencia = 24_000; var canales = 1
        while (p + 8 <= b.size) {
            val id = String(b, p, 4); val tam = bb.getInt(p + 4)
            if (id == "fmt ") { canales = bb.getShort(p + 10).toInt(); frecuencia = bb.getInt(p + 12) }
            if (id == "data") {
                val n = minOf(tam, b.size - p - 8) / 2
                val s = ShortArray(n / canales) { bb.getShort(p + 8 + it * 2 * canales) }
                return s to frecuencia
            }
            p += 8 + tam + (tam and 1)
        }
        throw IllegalArgumentException("WAV sin datos")
    }
}
