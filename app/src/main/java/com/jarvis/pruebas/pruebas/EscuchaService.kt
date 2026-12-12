package com.jarvis.pruebas.pruebas

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.jarvis.pruebas.MainActivity
import com.jarvis.pruebas.util.Registro

/**
 * Prueba 1: servicio en primer plano que mantiene el detector de palabra clave activo,
 * y cada 10 minutos anota si sigue vivo, la batería y cuánto audio ha procesado.
 */
class EscuchaService : Service() {
    private val id = "P1"
    private var escucha: Escucha? = null
    private val handler = Handler(Looper.getMainLooper())
    private var bloquesPrevios = 0L
    private var detecciones = 0
    private var pitido: ToneGenerator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_DETENER) {
            Registro.anotar(this, id, "Detenido por el usuario. ${estado()}")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (escucha != null) return START_NOT_STICKY

        crearCanal()
        startForeground(NOTIF, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        pitido = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
        escucha = Escucha(this, alDetectar = {
            detecciones++
            pitido?.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            Registro.anotar(this, id, "Detección de palabra clave (pantalla ${pantalla()})")
        }).also { it.iniciar() }
        Registro.anotar(this, id, "INICIO. ${estado()}")
        handler.postDelayed(latido, INTERVALO)
        return START_NOT_STICKY
    }

    private val latido = object : Runnable {
        override fun run() {
            val b = escucha?.bloques ?: 0
            val nuevos = b - bloquesPrevios
            bloquesPrevios = b
            // 10 minutos de audio continuo son 7500 bloques de 80 ms.
            Registro.anotar(this@EscuchaService, id,
                "VIVO. ${estado()} | audio procesado: $nuevos bloques (esperado ~7500) | detecciones: $detecciones")
            handler.postDelayed(this, INTERVALO)
        }
    }

    private fun estado(): String {
        val bm = getSystemService(BatteryManager::class.java)
        val nivel = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val cargando = bm.isCharging
        return "batería $nivel%${if (cargando) " (cargando)" else ""}, pantalla ${pantalla()}"
    }

    private fun pantalla(): String =
        if (getSystemService(PowerManager::class.java).isInteractive) "encendida" else "apagada"

    private fun crearCanal() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CANAL, "Escucha de JARVIS", NotificationManager.IMPORTANCE_LOW))
    }

    private fun notificacion(): Notification {
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val detener = PendingIntent.getService(this, 1,
            Intent(this, EscuchaService::class.java).setAction(ACCION_DETENER), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CANAL)
            .setContentTitle("JARVIS Pruebas escuchando")
            .setContentText("Prueba 1 en curso. El audio se analiza en el teléfono y no se guarda.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(abrir)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Detener", detener).build())
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        escucha?.detener(); escucha = null
        pitido?.release()
        Registro.anotar(this, id, "Servicio destruido (onDestroy)")
        super.onDestroy()
    }

    companion object {
        const val CANAL = "escucha"
        const val NOTIF = 1
        const val ACCION_DETENER = "com.jarvis.pruebas.DETENER"
        const val INTERVALO = 10 * 60_000L

        fun iniciar(ctx: Context) = ctx.startForegroundService(Intent(ctx, EscuchaService::class.java))
        fun detener(ctx: Context) = ctx.startService(Intent(ctx, EscuchaService::class.java).setAction(ACCION_DETENER))
    }
}
