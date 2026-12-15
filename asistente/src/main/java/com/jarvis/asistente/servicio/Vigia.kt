package com.jarvis.asistente.servicio

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.jarvis.asistente.despertador.AlarmaReceiver
import com.jarvis.asistente.util.Registro

/**
 * Vigía de la escucha: si el señor dejó a JARVIS encendido y el sistema lo cerró (ahorro de batería
 * de HyperOS, reinicio), avisa con una notificación para volver a encenderlo con un toque.
 * Android no deja abrir el micrófono solo desde segundo plano, por eso no se reenciende sin tocar.
 */
object Vigia {
    const val ACCION = "com.jarvis.asistente.VIGILAR"
    private const val NOTIF = 9_000
    private const val CANAL = "vigia"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    fun debeEscuchar(ctx: Context) = prefs(ctx).getBoolean("debe_escuchar", false)

    /** La escucha se encendió: se recuerda y se programa una revisión cada media hora. */
    fun encendida(ctx: Context) {
        prefs(ctx).edit().putBoolean("debe_escuchar", true).putBoolean("vigia_avisado", false).apply()
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF)
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_HALF_HOUR,
            AlarmManager.INTERVAL_HALF_HOUR, pendiente(ctx))
    }

    /** El señor la apagó a propósito: no hay nada que vigilar. */
    fun apagadaAPedido(ctx: Context) {
        prefs(ctx).edit().putBoolean("debe_escuchar", false).apply()
        ctx.getSystemService(AlarmManager::class.java).cancel(pendiente(ctx))
    }

    /** Revisión (cada media hora o al reiniciar): si debía escuchar y no escucha, avisa una vez. */
    fun revisar(ctx: Context, motivo: String) {
        if (!debeEscuchar(ctx) || JarvisService.activo) return
        if (motivo != "cierre") prefs(ctx).edit().putBoolean("vigia_avisado", false).apply()
        if (prefs(ctx).getBoolean("vigia_avisado", false)) return
        prefs(ctx).edit().putBoolean("vigia_avisado", true).apply()
        Registro.anotar(ctx, "Vigía", "La escucha estaba encendida y ya no lo está ($motivo); aviso para reencenderla")
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CANAL, "JARVIS se apagó", NotificationManager.IMPORTANCE_DEFAULT))
        val tocar = PendingIntent.getActivity(ctx, 9, Intent(ctx, ActivarActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(NOTIF, Notification.Builder(ctx, CANAL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS dejó de escuchar")
            .setContentText(when (motivo) {
                "reinicio" -> "El teléfono se reinició. Toque para encenderlo."
                "actualización" -> "JARVIS se actualizó. Toque para encenderlo."
                else -> "El sistema lo cerró. Toque para encenderlo."
            })
            .setContentIntent(tocar).setAutoCancel(true).build())
    }

    private fun pendiente(ctx: Context) = PendingIntent.getBroadcast(ctx, 9,
        Intent(ctx, AlarmaReceiver::class.java).setAction(ACCION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
