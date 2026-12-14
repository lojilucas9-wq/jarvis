package com.jarvis.asistente.util

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object Descargas {
    /** Descarga [url] a [destino], informando del progreso en MB. Sigue redirecciones. */
    fun bajar(url: String, destino: File, progreso: (Long, Long) -> Unit) {
        var actual = url
        var conn: HttpURLConnection
        var saltos = 0
        while (true) {
            conn = URL(actual).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            val code = conn.responseCode
            if (code in 300..399 && saltos < 10) {
                val loc = conn.getHeaderField("Location")
                actual = URL(URL(actual), loc).toString()
                conn.disconnect()
                saltos++
                continue
            }
            if (code != 200) throw RuntimeException("HTTP $code al descargar $actual")
            break
        }
        val total = conn.contentLengthLong
        val tmp = File(destino.parentFile, destino.name + ".part")
        conn.inputStream.use { input ->
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(1 shl 16)
                var leidos = 0L
                var ultimo = 0L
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
