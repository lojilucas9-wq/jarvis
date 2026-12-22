package com.jarvis.asistente.puente

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.servicio.JarvisService

/** Avisa lo que llega desde la computadora: notificación y, si la escucha está libre, JARVIS lo dice. */
object Avisos {
    private const val CANAL = "computadora"
    private var n = 100

    fun iniciar(ctx: Context) {
        val app = ctx.applicationContext
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Desde la computadora", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Archivos y textos que llegan desde la página de JARVIS en la computadora"
            })
        Puente.alRecibir = { tipo, detalle -> avisar(app, tipo, detalle) }
    }

    private fun avisar(ctx: Context, tipo: String, detalle: String?) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val abrirApp = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(ctx, CANAL).setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true).setContentIntent(abrirApp)
        when (tipo) {
            "archivo" -> {
                val ver = PendingIntent.getActivity(ctx, n, Intent(Intent.ACTION_VIEW, Uri.parse(detalle))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
                b.setContentTitle("Archivo desde la computadora").setContentText("Guardado en Descargas/JARVIS. Toque para abrirlo.").setContentIntent(ver)
                JarvisService.decir(ctx, "Señor, le llegó un archivo desde la computadora.")
            }
            "gesto" -> {
                // Lo que se soltó con la mano en la PC se abre directamente en pantalla.
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(detalle))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
                b.setContentTitle("Captura de la computadora").setContentText("Llegó con un gesto. Guardada en Descargas/JARVIS.")
            }
            "texto" -> {
                b.setContentTitle("Texto desde la computadora").setContentText(detalle).setStyle(Notification.BigTextStyle().bigText(detalle))
                // Se copia también al portapapeles, para pegarlo donde quiera.
                try {
                    ctx.getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Desde la computadora", detalle))
                } catch (_: Exception) {}
                JarvisService.decir(ctx, "Señor, le llegó un texto desde la computadora.")
            }
            "portapapeles" -> b.setContentTitle("Portapapeles actualizado").setContentText("Lo copiado en la computadora ya se puede pegar en el teléfono.")
            "emparejada" -> b.setContentTitle("Computadora emparejada").setContentText("Ya puede mandar y recibir cosas desde el navegador.")
            else -> return
        }
        nm.notify(n++, b.build())
    }
}
