package com.jarvis.asistente.servicio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.quicksettings.TileService
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.util.Registro
import kotlin.concurrent.thread

/**
 * Servicio de escucha de JARVIS. En la etapa 1 solo mantiene el micrófono abierto y cuenta
 * cuánto audio recibe (el audio se descarta al instante, nunca se guarda). En la etapa 2 aquí
 * se conectará el detector «Jarvis».
 */
class JarvisService : Service() {
    private val parte = "Escucha"
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var leyendo = false
    private var hilo: Thread? = null
    private var bloquesEnLatido = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACCION_APAGAR -> { apagar("desde la notificación"); return START_NOT_STICKY }
            ACCION_PAUSAR -> { pausar(); return START_NOT_STICKY }
            ACCION_REANUDAR -> { reanudar(); return START_NOT_STICKY }
        }
        if (activo) return START_NOT_STICKY

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Registro.anotar(this, parte, "ERROR: falta el permiso de micrófono; no se enciende")
            stopSelf()
            return START_NOT_STICKY
        }
        crearCanal()
        try {
            startForeground(NOTIF, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            // Android no deja abrir el micrófono si la app no se arrancó desde algo visible.
            Registro.anotar(this, parte, "ERROR al encender: ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        activo = true
        microfonoPausado = false
        abrirMicrofono()
        Registro.anotar(this, parte, "ENCENDIDA. ${bateria()}")
        handler.postDelayed(latido, LATIDO_MS)
        avisarCambio()
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun abrirMicrofono() {
        if (leyendo) return
        val tam = maxOf(AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 2560 * 2)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, tam * 2)
        } catch (e: Exception) {
            Registro.anotar(this, parte, "ERROR al abrir el micrófono: ${e.message}"); return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            Registro.anotar(this, parte, "ERROR: el micrófono no se pudo inicializar (¿otra app lo usa?)")
            rec.release(); return
        }
        leyendo = true
        hilo = thread(name = "jarvis-microfono") {
            val buf = ShortArray(1280) // 80 ms a 16 kHz
            try {
                rec.startRecording()
                while (leyendo) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) bloques++
                    // Etapa 2: aquí se le pasará `buf` al detector. Ahora se descarta.
                }
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
        }
    }

    private fun cerrarMicrofono() {
        leyendo = false
        hilo?.join(1000)
        hilo = null
    }

    private fun pausar() {
        if (!activo || microfonoPausado) return
        cerrarMicrofono()
        microfonoPausado = true
        Registro.anotar(this, parte, "Micrófono en pausa")
        refrescarNotificacion(); avisarCambio()
    }

    private fun reanudar() {
        if (!activo || !microfonoPausado) return
        microfonoPausado = false
        abrirMicrofono()
        Registro.anotar(this, parte, "Micrófono reanudado")
        refrescarNotificacion(); avisarCambio()
    }

    private fun apagar(motivo: String) {
        Registro.anotar(this, parte, "APAGADA ($motivo). ${bateria()}")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private val latido = object : Runnable {
        override fun run() {
            val nuevos = bloques - bloquesEnLatido
            bloquesEnLatido = bloques
            // Una hora de audio continuo son 45 000 bloques de 80 ms.
            Registro.anotar(this@JarvisService, parte,
                "Sigue encendida. ${bateria()} | audio en la última hora: $nuevos bloques (esperado ~45000 si no hubo pausa)")
            handler.postDelayed(this, LATIDO_MS)
        }
    }

    private fun bateria(): String {
        val bm = getSystemService(BatteryManager::class.java)
        val nivel = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return "Batería $nivel%${if (bm.isCharging) " (cargando)" else ""}"
    }

    private fun crearCanal() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "JARVIS escuchando", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Aviso fijo mientras JARVIS tiene el micrófono abierto"
            })
    }

    private fun accion(titulo: String, accion: String, codigo: Int) = Notification.Action.Builder(null, titulo,
        PendingIntent.getService(this, codigo, Intent(this, JarvisService::class.java).setAction(accion),
            PendingIntent.FLAG_IMMUTABLE)).build()

    private fun notificacion(): Notification {
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(abrir)
            .setOngoing(true)
        if (microfonoPausado) {
            b.setContentTitle("JARVIS en pausa")
                .setContentText("El micrófono está cerrado.")
                .addAction(accion("Reanudar", ACCION_REANUDAR, 2))
        } else {
            b.setContentTitle("JARVIS escuchando")
                .setContentText("El audio se analiza en el teléfono y no se guarda.")
                .addAction(accion("Pausar micrófono", ACCION_PAUSAR, 1))
        }
        return b.addAction(accion("Apagar", ACCION_APAGAR, 3)).build()
    }

    private fun refrescarNotificacion() =
        getSystemService(NotificationManager::class.java).notify(NOTIF, notificacion())

    private fun avisarCambio() {
        TileService.requestListeningState(this, ComponentName(this, JarvisTile::class.java))
        alCambiar?.invoke()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        cerrarMicrofono()
        activo = false
        microfonoPausado = false
        avisarCambio()
        super.onDestroy()
    }

    companion object {
        const val CANAL = "escucha"
        const val NOTIF = 1
        const val ACCION_APAGAR = "com.jarvis.asistente.APAGAR"
        const val ACCION_PAUSAR = "com.jarvis.asistente.PAUSAR"
        const val ACCION_REANUDAR = "com.jarvis.asistente.REANUDAR"
        const val LATIDO_MS = 60 * 60_000L

        @Volatile var activo = false; private set
        @Volatile var microfonoPausado = false; private set
        @Volatile var bloques = 0L; private set
        /** La pantalla principal se suscribe para refrescar el estado. */
        var alCambiar: (() -> Unit)? = null

        fun encender(ctx: Context) = ctx.startForegroundService(Intent(ctx, JarvisService::class.java))
        fun apagar(ctx: Context) = ctx.startService(Intent(ctx, JarvisService::class.java).setAction(ACCION_APAGAR))
    }
}
