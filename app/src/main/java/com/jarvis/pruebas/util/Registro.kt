package com.jarvis.pruebas.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro local de resultados. Todo se guarda solo en el teléfono,
 * en un archivo de texto dentro de la app. No se envía a ningún sitio.
 */
object Registro {
    private val formato = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private fun archivo(ctx: Context) = File(ctx.filesDir, "resultados.txt")

    @Synchronized
    fun anotar(ctx: Context, prueba: String, texto: String) {
        val linea = "${formato.format(Date())} [$prueba] $texto\n"
        archivo(ctx).appendText(linea)
    }

    fun leer(ctx: Context, prueba: String? = null): String {
        val f = archivo(ctx)
        if (!f.exists()) return ""
        val lineas = f.readLines()
        return (if (prueba == null) lineas else lineas.filter { it.contains("[$prueba]") })
            .joinToString("\n")
    }

    fun borrar(ctx: Context) {
        archivo(ctx).delete()
    }
}
