package com.jarvis.asistente.modelos

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.jarvis.asistente.util.Descargas
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Modelos grandes que no van dentro del APK: se descargan una vez con Wi-Fi y quedan en la
 * memoria interna de la app (se borran solo si se desinstala JARVIS).
 */
object Modelos {
    enum class Modelo(val titulo: String, val tamano: String, val etapa: String) {
        VOZ_DAVE("Voz «Dave» (Piper, español)", "~67 MB", "etapa 2"),
        GEMMA_E2B("Cerebro local Gemma 4 E2B", "~2,6 GB", "etapa 4"),
    }

    private const val PAQUETE_DAVE = "vits-piper-es_ES-davefx-medium"
    private const val URL_VOCES = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"
    private const val REPO_GEMMA = "gemma-4-E2B-it-litert-lm"

    fun dirVoz(ctx: Context) = File(ctx.filesDir, "voces/$PAQUETE_DAVE")
    private fun dirGemma(ctx: Context) = File(ctx.filesDir, "cerebro").apply { mkdirs() }

    fun archivoGemma(ctx: Context): File? =
        dirGemma(ctx).listFiles()?.firstOrNull { it.name.endsWith(".litertlm") }

    fun instalado(ctx: Context, m: Modelo): Boolean = when (m) {
        Modelo.VOZ_DAVE -> File(dirVoz(ctx), ".listo").exists()
        Modelo.GEMMA_E2B -> archivoGemma(ctx) != null
    }

    fun ocupaMb(ctx: Context, m: Modelo): Long = when (m) {
        Modelo.VOZ_DAVE -> dirVoz(ctx).walkTopDown().filter { it.isFile }.sumOf { it.length() }
        Modelo.GEMMA_E2B -> archivoGemma(ctx)?.length() ?: 0
    } / 1_000_000

    /** true si la conexión actual no se cobra por uso (Wi-Fi o similar). */
    fun conWifi(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun espacioLibreMb(ctx: Context) = ctx.filesDir.usableSpace / 1_000_000

    /**
     * Descarga con reintentos: si la conexión se corta, espera y retoma desde donde quedó
     * (hasta [INTENTOS] veces). Mantiene el Wi-Fi y el procesador despiertos mientras dura.
     */
    fun descargar(ctx: Context, m: Modelo, progreso: (String) -> Unit, alReintentar: (Int, String) -> Unit) {
        val wifi = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "jarvis:descarga")
        val cpu = ctx.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:descarga")
        wifi.acquire(); cpu.acquire(3 * 60 * 60_000L)
        try {
            var intento = 1
            while (true) {
                try {
                    when (m) {
                        Modelo.VOZ_DAVE -> bajarVoz(ctx, progreso)
                        Modelo.GEMMA_E2B -> bajarGemma(ctx, progreso)
                    }
                    return
                } catch (e: IOException) {
                    if (intento >= INTENTOS) throw e
                    alReintentar(intento, e.message ?: e.javaClass.simpleName)
                    progreso("Se cortó la conexión; reintento ${intento + 1} de $INTENTOS en 5 s…")
                    Thread.sleep(5000)
                    intento++
                }
            }
        } finally {
            if (wifi.isHeld) wifi.release()
            if (cpu.isHeld) cpu.release()
        }
    }

    private const val INTENTOS = 20

    fun borrar(ctx: Context, m: Modelo) {
        when (m) {
            Modelo.VOZ_DAVE -> dirVoz(ctx).deleteRecursively()
            Modelo.GEMMA_E2B -> dirGemma(ctx).deleteRecursively()
        }
    }

    private fun bajarVoz(ctx: Context, progreso: (String) -> Unit) {
        val base = File(ctx.filesDir, "voces").apply { mkdirs() }
        val tar = File(base, "$PAQUETE_DAVE.tar.bz2")
        Descargas.bajar(URL_VOCES + "$PAQUETE_DAVE.tar.bz2", tar) { l, t ->
            progreso("Descargando: ${l / 1_000_000} de ${if (t > 0) t / 1_000_000 else "?"} MB")
        }
        progreso("Descomprimiendo…")
        dirVoz(ctx).deleteRecursively()
        TarArchiveInputStream(BZip2CompressorInputStream(tar.inputStream().buffered(1 shl 16))).use { tin ->
            while (true) {
                val e = tin.nextEntry ?: break
                val f = File(base, e.name)
                // Nunca escribir fuera de la carpeta de voces.
                if (!f.canonicalPath.startsWith(base.canonicalPath + File.separator)) continue
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); FileOutputStream(f).use { tin.copyTo(it) } }
            }
        }
        tar.delete()
        if (dirVoz(ctx).listFiles { f -> f.name.endsWith(".onnx") }.isNullOrEmpty())
            throw RuntimeException("El paquete de voz no trae el modelo esperado")
        File(dirVoz(ctx), ".listo").writeText("ok")
    }

    private fun bajarGemma(ctx: Context, progreso: (String) -> Unit) {
        progreso("Buscando el archivo del modelo…")
        val info = JSONObject(Descargas.texto("https://huggingface.co/api/models/litert-community/$REPO_GEMMA"))
        val archivos = info.getJSONArray("siblings")
        val nombres = (0 until archivos.length()).map { archivos.getJSONObject(it).getString("rfilename") }
            .filter { it.endsWith(".litertlm") && !it.contains("/") }
        val prefijo = REPO_GEMMA.substringBefore("-litert")
        val elegido = nombres.firstOrNull { it == "$prefijo.litertlm" }
            ?: nombres.filterNot { n -> listOf("web", "npu", "qualcomm", "mediatek").any { n.contains(it, true) } }.firstOrNull()
            ?: throw RuntimeException("No encontré el archivo del modelo")
        // Se borran otros modelos, pero no el «.part» de este, para poder retomarlo.
        dirGemma(ctx).listFiles()?.filter { !it.name.startsWith(elegido) }?.forEach { it.delete() }
        val destino = File(dirGemma(ctx), elegido)
        Descargas.bajar("https://huggingface.co/litert-community/$REPO_GEMMA/resolve/main/$elegido", destino) { l, t ->
            progreso("Descargando: ${l / 1_000_000} de ${if (t > 0) t / 1_000_000 else "?"} MB")
        }
    }
}
