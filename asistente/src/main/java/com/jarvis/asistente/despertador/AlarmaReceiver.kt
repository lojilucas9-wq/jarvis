package com.jarvis.asistente.despertador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.util.Registro

/** Recibe la hora de las alarmas y recordatorios, y el reinicio del teléfono (para reprogramarlos). */
class AlarmaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Despertador.ACCION_SONAR -> {
                val a = Despertador.disparada(ctx, intent.getIntExtra(Despertador.EXTRA_ID, -1))
                if (a == null) { Registro.anotar(ctx, "Despertador", "Sonó una alarma que ya no estaba en la lista; se ignora"); return }
                Registro.anotar(ctx, "Despertador", "Suena la alarma${if (a.respaldo) " de respaldo" else if (a.pospuesta) " pospuesta" else ""}")
                SonandoService.sonar(ctx, a)
            }
            Recordatorios.ACCION -> {
                val r = Recordatorios.disparado(ctx, intent.getIntExtra(Recordatorios.EXTRA_ID, -1)) ?: return
                avisarRecordatorio(ctx, r)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                val n = Despertador.reprogramar(ctx)
                val vencidos = Recordatorios.reprogramar(ctx)
                Registro.anotar(ctx, "Despertador", "Reprogramadas $n alarmas y ${Recordatorios.lista(ctx).size} recordatorios (${intent.action?.substringAfterLast('.')})")
                vencidos.forEach { avisarRecordatorio(ctx, it, tarde = true) }
            }
        }
    }

    companion object {
        const val CANAL_RECORDATORIOS = "recordatorios"

        fun avisarRecordatorio(ctx: Context, r: Recordatorio, tarde: Boolean = false) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CANAL_RECORDATORIOS, "Recordatorios", NotificationManager.IMPORTANCE_HIGH))
            val abrir = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            nm.notify(10_000 + r.id, Notification.Builder(ctx, CANAL_RECORDATORIOS)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(if (tarde) "Recordatorio (mientras el teléfono estaba apagado)" else "Recordatorio de JARVIS")
                .setContentText(r.texto)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(abrir).setAutoCancel(true).build())
            Registro.anotar(ctx, "Recordatorio", "Avisado${if (tarde) " con retraso" else ""} (el texto no se guarda en el registro)")
            if (JarvisService.activo) JarvisService.decirRecordatorio(ctx, r.texto)
        }
    }
}
