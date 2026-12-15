package com.jarvis.asistente.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro local de JARVIS. Solo anota qué pasó (arranques, pausas, descargas, errores),
 * nunca audio, texto de mensajes, contraseñas ni claves. No sale del teléfono salvo que
 * el usuario lo comparta a mano.
 */
object Registro {
    private val formato = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private const val MAX_BYTES = 1024 * 1024

    private fun archivo(ctx: Context) = File(ctx.filesDir, "registro.txt")

    @Synchronized
    fun anotar(ctx: Context, parte: String, texto: String) {
        val f = archivo(ctx)
        if (f.exists() && f.length() > MAX_BYTES) {
            // Se conserva la segunda mitad para que el archivo no crezca sin límite.
            val resto = f.readText().let { it.substring(it.length / 2) }
            f.writeText(resto.substringAfter('\n'))
        }
        f.appendText("${formato.format(Date())} [$parte] $texto\n")
    }

    fun leer(ctx: Context): String = archivo(ctx).let { if (it.exists()) it.readText() else "" }

    fun borrar(ctx: Context) { archivo(ctx).delete() }
}
