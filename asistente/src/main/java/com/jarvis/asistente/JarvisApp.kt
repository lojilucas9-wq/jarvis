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
    }
}
