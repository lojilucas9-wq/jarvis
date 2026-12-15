package com.jarvis.asistente.memoria

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * Memoria local de JARVIS: datos que el señor le pidió recordar («recordá que mi hermana se llama Ana»).
 * Vive solo en la memoria interna de la app (memoria.json); no se sube a ningún lado, no va al registro
 * y se borra si se desinstala JARVIS o si se le dice «olvidá todo».
 */
object Memoria {
    const val MAXIMO = 40
    private val lock = Any()

    private fun archivo(ctx: Context) = File(ctx.filesDir, "memoria.json")

    fun datos(ctx: Context): List<String> {
        val f = archivo(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val a = JSONArray(f.readText())
            (0 until a.length()).map { a.getString(it) }
        } catch (_: Exception) { emptyList() }
    }

    private fun guardar(ctx: Context, lista: List<String>) {
        val f = archivo(ctx)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(JSONArray(lista).toString())
        tmp.renameTo(f)
    }

    /** Agrega un dato. Si ya hay [MAXIMO], se descarta el más viejo. */
    fun recordar(ctx: Context, dato: String) {
        val limpio = dato.trim().trimEnd('.', ' ').replaceFirstChar { it.uppercase() }
        if (limpio.isEmpty()) return
        synchronized(lock) { recordarLimpio(ctx, limpio) }
    }

    private fun recordarLimpio(ctx: Context, limpio: String) {
        val lista = datos(ctx).filter { !it.equals(limpio, ignoreCase = true) }.toMutableList()
        lista.add(limpio)
        while (lista.size > MAXIMO) lista.removeAt(0)
        guardar(ctx, lista)
    }

    /** Olvida los datos que contengan todas las palabras importantes de [que]. Devuelve cuántos borró. */
    fun olvidar(ctx: Context, que: String, normalizar: (String) -> String): Int {
        val palabras = normalizar(que).split(" ").filter { it.length > 2 }
        if (palabras.isEmpty()) return 0
        synchronized(lock) {
        val lista = datos(ctx)
        val quedan = lista.filterNot { d -> val n = normalizar(d); palabras.all { n.contains(it) } }
        guardar(ctx, quedan)
        return lista.size - quedan.size
        }
    }

    /** Borra un dato exacto (desde la pantalla de memoria). */
    fun borrar(ctx: Context, dato: String) { synchronized(lock) { guardar(ctx, datos(ctx).filter { it != dato }) } }

    fun olvidarTodo(ctx: Context) { synchronized(lock) { archivo(ctx).delete() } }
}
