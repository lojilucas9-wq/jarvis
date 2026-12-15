package com.jarvis.asistente.util

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object Descargas {
    /**
     * Descarga [url] a [destino], informando del progreso. Sigue redirecciones y, si queda un
     * archivo «.part» de un intento anterior, retoma desde donde se cortó (cabecera Range).
     */
    fun bajar(url: String, destino: File, progreso: (Long, Long) -> Unit) {
        val tmp = File(destino.parentFile, destino.name + ".part")
        val yaBajado = if (tmp.exists()) tmp.length() else 0L
        var actual = url
        var conn: HttpURLConnection
        var saltos = 0
        while (true) {
            conn = URL(actual).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            if (yaBajado > 0) conn.setRequestProperty("Range", "bytes=$yaBajado-")
            val code = conn.responseCode
            if (code in 300..399 && saltos < 10) {
                val loc = conn.getHeaderField("Location")
                actual = URL(URL(actual), loc).toString()
                conn.disconnect()
                saltos++
                continue
            }
            if (code == 416 && yaBajado > 0) {
                // El servidor dice que ya no queda nada por bajar: el «.part» está completo.
                conn.disconnect()
                if (destino.exists()) destino.delete()
                if (!tmp.renameTo(destino)) throw RuntimeException("No se pudo guardar ${destino.name}")
                return
            }
            if (code != 200 && code != 206) throw RuntimeException("HTTP $code al descargar")
            break
        }
        val retoma = conn.responseCode == 206
        val inicio = if (retoma) yaBajado else 0L
        val total = if (conn.contentLengthLong > 0) inicio + conn.contentLengthLong else -1L
        conn.inputStream.use { input ->
            FileOutputStream(tmp, retoma).use { out ->
                val buf = ByteArray(1 shl 16)
                var leidos = inicio
                var ultimo = inicio
                progreso(leidos, total)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    leidos += n
                    if (leidos - ultimo > 2_000_000) {
                        progreso(leidos, total); ultimo = leidos
                    }
                }
                progreso(leidos, total)
                if (total > 0 && leidos < total) throw java.io.IOException("Descarga incompleta ($leidos de $total)")
            }
        }
        if (destino.exists()) destino.delete()
        if (!tmp.renameTo(destino)) throw RuntimeException("No se pudo guardar ${destino.name}")
    }

    fun texto(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 30000
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    fun descomprimir(zip: File, destino: File) {
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                val f = File(destino, e.name)
                if (!f.canonicalPath.startsWith(destino.canonicalPath)) continue
                if (e.isDirectory) f.mkdirs() else {
                    f.parentFile?.mkdirs()
                    FileOutputStream(f).use { zis.copyTo(it) }
                }
            }
        }
    }
}
