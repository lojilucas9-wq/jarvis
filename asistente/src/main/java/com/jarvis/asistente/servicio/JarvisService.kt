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
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.quicksettings.TileService
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.ordenes.Acciones
import com.jarvis.asistente.ordenes.Interprete
import com.jarvis.asistente.util.Registro
import com.jarvis.asistente.voz.Detector
import com.jarvis.asistente.voz.Habla
import com.jarvis.asistente.voz.Oido
import kotlin.concurrent.thread

/**
 * Servicio de escucha de JARVIS (etapa 2): el micrófono pasa cada bloque de audio al detector
 * «Jarvis». Al detectarlo, cierra su micrófono, abre el reconocedor sin conexión, repite en voz
 * alta lo que entendió y vuelve a escuchar. El audio se descarta al instante y nunca se guarda;
 * lo entendido queda solo en memoria (para mostrarlo en pantalla) y no se anota en el registro.
 */
class JarvisService : Service() {
    private val parte = "Escucha"
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var leyendo = false
    private var hilo: Thread? = null
    private var bloquesEnLatido = 0L
    private var oido: Oido? = null
    private var pitido: ToneGenerator? = null
    private var ultimaDeteccion = 0L
    @Volatile private var saludosPedidos = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACCION_APAGAR -> { apagar(intent.getStringExtra(EXTRA_ORIGEN) ?: "desde la notificación"); return START_NOT_STICKY }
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
        atendiendo = false
        oido = Oido(this)
        pitido = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) } catch (_: Exception) { null }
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
            Registro.anotar(this, parte, "Cargando el detector…")
            val detector = try { Detector(this).also { Registro.anotar(this, parte, "Detector listo") } } catch (e: Throwable) {
                Registro.anotar(this, parte, "ERROR al cargar el detector: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            if (!saludosPedidos) {
                saludosPedidos = true
                thread(name = "jarvis-saludos") {
                    Registro.anotar(this, parte, "Preparando saludos con la voz Dave…")
                    val ok = Habla.prepararSaludos(this)
                    Registro.anotar(this, parte, if (ok) "Saludos listos" else "Saludos no disponibles (se usará el pitido)")
                }
            }
            val buf = ShortArray(Detector.BLOQUE) // 80 ms a 16 kHz
            var detectado = false
            try {
                rec.startRecording()
                while (leyendo) {
                    var leidos = 0
                    while (leidos < buf.size && leyendo) {
                        val n = rec.read(buf, leidos, buf.size - leidos)
                        if (n <= 0) break
                        leidos += n
                    }
                    if (leidos < buf.size) continue
                    bloques++
                    val puntaje = detector?.procesar(buf) ?: 0f
                    val ahora = System.currentTimeMillis()
                    if (puntaje >= Detector.UMBRAL && ahora - ultimaDeteccion > 2000) {
                        ultimaDeteccion = ahora
                        detecciones++
                        Registro.anotar(this, parte, "«Jarvis» detectado (puntaje ${"%.2f".format(puntaje)}, pantalla ${pantalla()})")
                        detectado = true
                        leyendo = false
                    }
                }
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
                detector?.close()
            }
            if (detectado) handler.post { atender() }
        }
    }

    /** Después de «Jarvis»: «Sí, señor», reconocedor, respuesta en voz alta y vuelta a escuchar. */
    private fun atender() {
        hilo = null
        if (!activo) return
        atendiendo = true
        avisarCambio()
        // En lugar del pitido, JARVIS contesta «Sí, señor» (o similar) con la voz Dave.
        // El reconocedor se abre recién cuando termina de hablar, para no escucharse a sí mismo.
        thread(name = "jarvis-saludo") {
            val dijo = try { Habla.saludo() } catch (_: Exception) { false }
            if (!dijo) { pitido?.startTone(ToneGenerator.TONE_PROP_BEEP, 120); Thread.sleep(150) }
            handler.post { escucharOrden() }
            // Si Dave se descargó después de encender la escucha, se preparan los saludos para la próxima.
            if (!dijo) Habla.prepararSaludos(this)
        }
    }

    private fun escucharOrden() {
        if (!activo || !atendiendo) return
        run {
            val o = oido ?: return
            o.escuchar { texto, error, ms ->
                val respuesta: String?
                if (!texto.isNullOrBlank()) {
                    frasesEntendidas++
                    ultimaFrase = texto
                    val palabras = texto.split(Regex("\\s+")).size
                    Registro.anotar(this, parte, "Orden escuchada: $palabras palabras en $ms ms (el texto no se guarda)")
                    respuesta = null
                } else {
                    fallos++
                    ultimaFrase = null
                    val motivo = Oido.describir(error ?: 0)
                    Registro.anotar(this, parte, "No se entendió la orden: $motivo ($ms ms)")
                    respuesta = when (error) {
                        // Silencio después de «Sí, señor» (por ejemplo, «¿estás ahí, Jarvis?»): no dice nada más.
                        android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                        android.speech.SpeechRecognizer.ERROR_NO_MATCH -> "Disculpe, señor, no le entendí."
                        else -> "No pude escucharle, señor: $motivo."
                    }
                }
                avisarCambio()
                thread(name = "jarvis-habla") {
                    val inicio = System.currentTimeMillis()
                    val orden = texto?.takeIf { it.isNotBlank() }?.let { Interprete.interpretar(it) }
                    val dicho = orden?.let { Acciones.ejecutar(this, it) } ?: respuesta
                    if (orden != null) ultimaAccion = orden.tipo
                    if (dicho != null) {
                        val voz = try { Habla.decir(this, dicho) } catch (e: Exception) { "error: ${e.message}" }
                        Registro.anotar(this, parte, "Respondió con voz $voz en ${System.currentTimeMillis() - inicio} ms")
                    }
                    handler.post {
                        atendiendo = false
                        if (activo && !microfonoPausado) abrirMicrofono()
                        avisarCambio()
                    }
                }
            }
        }
    }

    private fun pantalla(): String =
        if (getSystemService(android.os.PowerManager::class.java).isInteractive) "encendida" else "apagada"

    private fun cerrarMicrofono() {
        leyendo = false
        hilo?.join(1000)
        hilo = null
    }

    private fun pausar() {
        if (!activo || microfonoPausado) return
        oido?.cancelar(); atendiendo = false
        cerrarMicrofono()
        microfonoPausado = true
        Registro.anotar(this, parte, "Micrófono en pausa")
        refrescarNotificacion(); avisarCambio()
    }

    private fun reanudar() {
        if (!activo || !microfonoPausado) return
        microfonoPausado = false
        if (!atendiendo) abrirMicrofono()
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
                "Sigue encendida. ${bateria()} | audio en la última hora: $nuevos bloques (~45000 si no hubo pausas) | " +
                    "detecciones en total: $detecciones")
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
                .setContentText("Decí «Jarvis». El audio se analiza en el teléfono y no se guarda.")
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
        oido?.cancelar(); oido = null
        cerrarMicrofono()
        pitido?.release(); pitido = null
        Habla.liberar()
        activo = false
        microfonoPausado = false
        atendiendo = false
        avisarCambio()
        super.onDestroy()
    }

    companion object {
        const val CANAL = "escucha"
        const val NOTIF = 1
        const val ACCION_APAGAR = "com.jarvis.asistente.APAGAR"
        const val ACCION_PAUSAR = "com.jarvis.asistente.PAUSAR"
        const val ACCION_REANUDAR = "com.jarvis.asistente.REANUDAR"
        const val EXTRA_ORIGEN = "origen"
        const val LATIDO_MS = 60 * 60_000L

        @Volatile var activo = false; private set
        @Volatile var microfonoPausado = false; private set
        @Volatile var bloques = 0L; private set
        @Volatile var atendiendo = false; private set
        @Volatile var detecciones = 0; private set
        @Volatile var frasesEntendidas = 0; private set
        @Volatile var fallos = 0; private set
        /** Última orden entendida: solo en memoria, para mostrarla en pantalla. */
        @Volatile var ultimaFrase: String? = null; private set
        /** Tipo de la última acción (hora, alarma…), para mostrarlo en pantalla. */
        @Volatile var ultimaAccion: String? = null; private set
        /** La pantalla principal se suscribe para refrescar el estado. */
        var alCambiar: (() -> Unit)? = null

        fun encender(ctx: Context) = ctx.startForegroundService(Intent(ctx, JarvisService::class.java))
        fun apagar(ctx: Context, origen: String) = ctx.startService(
            Intent(ctx, JarvisService::class.java).setAction(ACCION_APAGAR).putExtra(EXTRA_ORIGEN, origen))
    }
}
