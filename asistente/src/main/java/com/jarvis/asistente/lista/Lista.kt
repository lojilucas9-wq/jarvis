package com.jarvis.asistente.lista

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * Lista de compras de JARVIS («anotá pan y leche», «¿qué hay en la lista?», «ya compré el pan»).
 * Vive solo en la memoria interna de la app (lista.json); no va al registro ni sale del teléfono.
 */
object Lista {
    const val MAXIMO = 80
    private val lock = Any()
    private fun archivo(ctx: Context) = File(ctx.filesDir, "lista.json")

    fun items(ctx: Context): List<String> {
        val f = archivo(ctx)
        if (!f.exists()) return emptyList()
        return try { JSONArray(f.readText()).let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Exception) { emptyList() }
    }

    private fun guardar(ctx: Context, l: List<String>) {
        val f = archivo(ctx); val tmp = File(f.path + ".tmp")
        tmp.writeText(JSONArray(l).toString()); tmp.renameTo(f)
    }

    private fun clave(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("^(?:el|la|los|las|un|una|unos|unas) "), "").trim()

    /** Agrega cosas sin repetir. Devuelve cuántas eran nuevas. */
    fun agregar(ctx: Context, cosas: List<String>): Int = synchronized(lock) {
        val l = items(ctx).toMutableList()
        var nuevas = 0
        cosas.map { it.trim().trimEnd('.', ' ').replaceFirstChar { c -> c.uppercase() } }.filter { it.isNotEmpty() }.forEach { c ->
            if (l.none { clave(it) == clave(c) }) { l += c; nuevas++ }
        }
        while (l.size > MAXIMO) l.removeAt(0)
        guardar(ctx, l); nuevas
    }

    /** Quita lo que coincida con [cosa] (sin artículos ni tildes). Devuelve cuántas quitó. */
    fun quitar(ctx: Context, cosa: String): Int = synchronized(lock) {
        val k = clave(cosa)
        if (k.isEmpty()) return 0
        val l = items(ctx)
        val queda = l.filterNot { val c = clave(it); c == k || c.startsWith("$k ") || k.startsWith("$c ") || c.removeSuffix("s") == k.removeSuffix("s") }
        guardar(ctx, queda); l.size - queda.size
    }

    fun quitarExacto(ctx: Context, item: String) = synchronized(lock) { guardar(ctx, items(ctx).filter { it != item }) }

    fun vaciar(ctx: Context): Int = synchronized(lock) { val n = items(ctx).size; guardar(ctx, emptyList()); n }

    /** «pan, leche y dos kilos de papas» → [pan, leche, dos kilos de papas]. */
    fun separar(texto: String): List<String> =
        texto.split(Regex(",|\\s+y\\s+|\\s+e\\s+(?=[iíIÍ])|\\s+más\\s+|\\s+mas\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
}
