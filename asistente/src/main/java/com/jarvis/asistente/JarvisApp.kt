package com.jarvis.asistente

import android.app.Application
import com.jarvis.asistente.util.Registro

/**
 * Anota en el registro cualquier error que cierre la app (tipo de error y dónde ocurrió, sin datos
 * privados), para poder diagnosticarlo desde «Compartir registro».
 */
class JarvisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            try {
                val donde = e.stackTrace.take(6).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                val causa = e.cause?.let { " | causa: ${it.javaClass.simpleName}: ${it.message}" } ?: ""
                Registro.anotar(this, "CIERRE", "Hilo ${hilo.name}: ${e.javaClass.simpleName}: ${e.message}$causa | en $donde")
            } catch (_: Throwable) {}
            anterior?.uncaughtException(hilo, e)
        }
        com.jarvis.asistente.puente.Avisos.iniciar(this)
        anotarCierresAnteriores()
    }

    /**
     * Por qué terminó la app las veces anteriores, según Android (cierres nativos, falta de memoria, el
     * límite de memoria de Android 17 «MemoryLimiter»…), que el manejador de arriba no llega a ver.
     */
    private fun anotarCierresAnteriores() = Thread {
        try {
            val prefs = getSharedPreferences("cierres", MODE_PRIVATE)
            val visto = prefs.getLong("ultimo", 0)
            val am = getSystemService(android.app.ActivityManager::class.java)
            val lista = am.getHistoricalProcessExitReasons(packageName, 0, 10).filter { it.timestamp > visto }
            for (r in lista.sortedBy { it.timestamp }) {
                val motivo = when (r.reason) {
                    android.app.ApplicationExitInfo.REASON_CRASH -> "cierre por error de Java"
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "cierre nativo (librería interna)"
                    android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "falta de memoria del sistema"
                    android.app.ApplicationExitInfo.REASON_ANR -> "app trabada (ANR)"
                    android.app.ApplicationExitInfo.REASON_SIGNALED -> "señal ${r.status}"
                    android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "uso excesivo de recursos"
                    android.app.ApplicationExitInfo.REASON_OTHER -> "otro motivo del sistema"
                    android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "cerrada por el usuario"
                    android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "terminó sola"
                    17 -> "límite de memoria de Android (MemoryLimiter)"
                    else -> "motivo ${r.reason}"
                }
                if (r.reason == android.app.ApplicationExitInfo.REASON_USER_REQUESTED || r.reason == android.app.ApplicationExitInfo.REASON_EXIT_SELF) continue
                val mb = r.pss / 1024
                val cuando = java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.US).format(java.util.Date(r.timestamp))
                Registro.anotar(this, "CIERRE", "Android cerró la app el $cuando: $motivo · memoria ${mb} MB · ${r.description?.take(200) ?: ""}")
            }
            lista.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong("ultimo", it).apply() }
        } catch (_: Throwable) {}
    }.start()
}
