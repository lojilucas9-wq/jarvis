package com.jarvis.asistente.documentos

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.jarvis.asistente.ordenes.Interprete
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Un documento creado por JARVIS. [marca] = fecha y tamaño del archivo cuando JARVIS lo guardó por última vez. */
class Documento(val id: Long, val nombre: String, val fecha: Long, val marca: String, val parrafos: List<Parrafo>) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id)
}

/**
 * Documentos dictados. El .docx queda en Documentos/JARVIS (visible en Archivos y en Word) y JARVIS
 * guarda aparte los párrafos, para poder seguir otro día. El texto nunca va al registro.
 */
object Documentos {
    private const val WORD = "com.microsoft.office.word"
    private const val CARPETA = "Documents/JARVIS"
    private val lock = Any()

    private fun dir(ctx: Context) = File(ctx.filesDir, "documentos").apply { mkdirs() }
    private fun borrador(ctx: Context) = File(dir(ctx), "borrador.json")

    private fun aJson(l: List<Parrafo>) = JSONArray().apply { l.forEach { put(JSONObject().put("t", it.texto).put("n", it.nivel)) } }
    private fun deJson(a: JSONArray) = (0 until a.length()).map { i -> a.getJSONObject(i).let { Parrafo(it.getString("t"), it.optInt("n")) } }

    private fun escribir(f: File, t: String) { val tmp = File(f.path + ".tmp"); tmp.writeText(t); tmp.renameTo(f) }

    // ── Borrador en curso: se guarda con cada frase, así un cierre no pierde lo dictado ──

    fun guardarBorrador(ctx: Context, b: Borrador, sigue: Long?) = synchronized(lock) {
        escribir(borrador(ctx), JSONObject().put("nombre", b.nombre ?: "").put("sigue", sigue ?: 0L).put("p", aJson(b.lista())).toString())
    }

    fun borrarBorrador(ctx: Context) = synchronized(lock) { borrador(ctx).delete() }

    /** Si quedó un dictado a medias (la app se cerró), lo pasa a un .docx. Devuelve su nombre, o null. */
    fun recuperar(ctx: Context): String? {
        val f = borrador(ctx)
        if (!f.exists()) return null
        val d = try {
            val j = JSONObject(f.readText()); val l = deJson(j.getJSONArray("p"))
            if (l.isEmpty()) null else guardar(ctx, l, "Recuperado, " + Borrador.nombrePara(j.optString("nombre").ifEmpty { null }, l), null)
        } catch (_: org.json.JSONException) { null }
        borrarBorrador(ctx)
        return d?.nombre
    }

    // ── Documentos ──

    fun lista(ctx: Context): List<Documento> = synchronized(lock) {
        dir(ctx).listFiles { f -> f.name.startsWith("doc_") && f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            try {
                val j = JSONObject(f.readText())
                Documento(j.getLong("id"), j.getString("nombre"), j.getLong("fecha"), j.optString("marca"), deJson(j.getJSONArray("p")))
            } catch (_: Exception) { null }
        }.filter { marca(ctx, it.uri) != null }.sortedByDescending { it.fecha }
    }

    /** El que se nombró, o el último. */
    fun buscar(ctx: Context, dicho: String?): Documento? {
        val l = lista(ctx)
        if (dicho.isNullOrBlank()) return l.firstOrNull()
        val palabras = Interprete.normalizar(dicho).split(" ").filter { it.length > 2 }
        if (palabras.isEmpty()) return l.firstOrNull()
        return l.firstOrNull { d -> val n = Interprete.normalizar(d.nombre); palabras.all { it in n } }
    }

    /** ¿Lo cambiaron por fuera (en Word) desde que JARVIS lo guardó? */
    fun cambiado(ctx: Context, d: Documento) = marca(ctx, d.uri) != d.marca

    private fun marca(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) "${it.getLong(0)}-${it.getLong(1)}" else null
        }
    } catch (_: Exception) { null }

    /** Crea el .docx o, si [sobre] no es null, reescribe ese. */
    fun guardar(ctx: Context, parrafos: List<Parrafo>, nombre: String, sobre: Documento?): Documento = synchronized(lock) {
        val cr = ctx.contentResolver
        val bytes = Docx.crear(parrafos)
        val uri = sobre?.uri ?: cr.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$nombre.docx")
            put(MediaStore.MediaColumns.MIME_TYPE, Docx.MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, CARPETA)
        }) ?: throw IllegalStateException("no se pudo crear el archivo")
        (cr.openOutputStream(uri, "wt") ?: throw IllegalStateException("no se pudo escribir el archivo")).use { it.write(bytes) }
        val id = ContentUris.parseId(uri)
        val d = Documento(id, sobre?.nombre ?: nombre, System.currentTimeMillis(), marca(ctx, uri) ?: "", parrafos)
        escribir(File(dir(ctx), "doc_$id.json"), JSONObject().put("id", id).put("nombre", d.nombre).put("fecha", d.fecha)
            .put("marca", d.marca).put("p", aJson(parrafos)).toString())
        d
    }

    /** Abre el documento en Word; si no está instalado, en la app que el teléfono tenga para .docx. false = ninguna. */
    fun abrir(ctx: Context, d: Documento): Boolean {
        fun intento(paquete: String?) = Intent(Intent.ACTION_VIEW).setDataAndType(d.uri, Docx.MIME).setPackage(paquete)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        for (p in listOf(WORD, null)) try { ctx.startActivity(intento(p)); return true } catch (_: android.content.ActivityNotFoundException) {}
        return false
    }
}
