package com.jarvis.asistente.despertador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import com.jarvis.asistente.util.Registro

/**
 * Hace sonar la alarma: tono o canción elegida, en el volumen de alarma, con vibración, y muestra
 * la pantalla de alarma encima del bloqueo. Si nadie la apaga en 10 minutos, se calla sola.
 */
class SonandoService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var jugador: MediaPlayer? = null
    private var cpu: PowerManager.WakeLock? = null
    private var respaldo = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACCION_DETENER -> { detener(posponer = false); return START_NOT_STICKY }
            ACCION_POSPONER -> { detener(posponer = true); return START_NOT_STICKY }
        }
        respaldo = intent?.getBooleanExtra(EXTRA_RESPALDO, false) ?: false
        crearCanal()
        try {
            startForeground(NOTIF, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: Exception) {
            Registro.anotar(this, PARTE, "ERROR al mostrar la alarma: ${e.javaClass.simpleName}: ${e.message}")
        }
        sonando = true
        cpu = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:alarma").apply { acquire(11 * 60_000L) }
        reproducir()
        vibrar()
        // Además de la notificación de pantalla completa, se intenta abrir la pantalla directamente.
        if (Settings.canDrawOverlays(this)) try {
            startActivity(Intent(this, SonandoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_RESPALDO, respaldo))
        } catch (_: Exception) {}
        handler.postDelayed({
            Registro.anotar(this, PARTE, "Nadie apagó la alarma en 10 minutos; se calló sola")
            terminar()
        }, 10 * 60_000L)
        return START_NOT_STICKY
    }

    private fun reproducir() {
        val atributos = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        fun probar(uri: android.net.Uri): Boolean = try {
            jugador = MediaPlayer().apply {
                setAudioAttributes(atributos)
                setDataSource(this@SonandoService, uri)
                isLooping = true
                prepare(); start()
            }
            true
        } catch (e: Exception) {
            jugador?.release(); jugador = null
            Registro.anotar(this, PARTE, "No se pudo reproducir el sonido elegido (${e.javaClass.simpleName}); uso el tono del teléfono")
            false
        }
        if (!probar(Despertador.sonido(this))) probar(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
    }

    private fun vibrar() = try {
        getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 800, 800), 0),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    } catch (_: Exception) {}

    private fun detener(posponer: Boolean) {
        if (!sonando) { stopSelf(); return }
        if (posponer) {
            Despertador.programarEn(this, System.currentTimeMillis() + Despertador.RESPALDO_MS, respaldo = respaldo, pospuesta = true)
            Registro.anotar(this, PARTE, "Alarma pospuesta 10 minutos")
        } else {
            Registro.anotar(this, PARTE, "Alarma detenida")
            // Respaldo: si no es ya la de respaldo, JARVIS deja otra a los 10 minutos, sin preguntar.
            if (!respaldo) Despertador.programarEn(this, System.currentTimeMillis() + Despertador.RESPALDO_MS, respaldo = true)
            // La rutina de JARVIS (saludo, respuesta, clima) la arranca la pantalla de alarma, que está visible.
        }
        terminar()
    }

    private fun terminar() {
        handler.removeCallbacksAndMessages(null)
        jugador?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        jugador = null
        try { getSystemService(VibratorManager::class.java).defaultVibrator.cancel() } catch (_: Exception) {}
        cpu?.let { if (it.isHeld) it.release() }
        sonando = false
        alCambiar?.invoke()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (sonando) terminar()
        super.onDestroy()
    }

    private fun crearCanal() {
        val c = NotificationChannel(CANAL, "Alarmas de JARVIS", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(c)
    }

    private fun notificacion(): Notification {
        fun pantalla(accion: String?, codigo: Int) = PendingIntent.getActivity(this, codigo,
            Intent(this, SonandoActivity::class.java).setAction(accion).putExtra(EXTRA_RESPALDO, respaldo)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (respaldo) "Alarma de respaldo" else "Alarma de JARVIS")
            .setContentText("Toque para apagarla o posponerla")
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setFullScreenIntent(pantalla(null, 20), true)
            .setContentIntent(pantalla(null, 20))
            // Los botones pasan por la pantalla de alarma: así JARVIS puede abrir el micrófono después.
            .addAction(Notification.Action.Builder(null, "Posponer 10 min", pantalla(ACCION_POSPONER, 21)).build())
            .addAction(Notification.Action.Builder(null, "Detener", pantalla(ACCION_DETENER, 22)).build())
            .build()
    }

    companion object {
        private const val PARTE = "Despertador"
        const val CANAL = "alarma"
        const val NOTIF = 7
        const val ACCION_DETENER = "com.jarvis.asistente.ALARMA_DETENER"
        const val ACCION_POSPONER = "com.jarvis.asistente.ALARMA_POSPONER"
        const val EXTRA_RESPALDO = "respaldo"
        @Volatile var sonando = false; private set
        var alCambiar: (() -> Unit)? = null

        fun sonar(ctx: Context, a: Alarma) = ctx.startForegroundService(
            Intent(ctx, SonandoService::class.java).putExtra(EXTRA_RESPALDO, a.respaldo))

        fun enviar(ctx: Context, accion: String) = ctx.startService(Intent(ctx, SonandoService::class.java).setAction(accion))
    }
}
