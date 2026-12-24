package com.jarvis.asistente.gestos

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Size
import android.widget.Toast
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.jarvis.asistente.puente.Puente
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.util.Registro
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor

/**
 * Gestos de la mano (versión 2): la cámara de adelante mira la mano. Palma abierta → puño = «agarrar»
 * lo que hay en pantalla; volver a abrir la mano = «soltarlo» en la computadora (por el puente Wi‑Fi).
 * Se apaga solo a los 10 minutos o desde la notificación. Las imágenes no se guardan en el teléfono.
 */
class GestosService : Service() {
    private val parte = "Gestos"
    private val main = Handler(Looper.getMainLooper())
    private var hilo: HandlerThread? = null
    private var bg: Handler? = null
    private var proyeccion: MediaProjection? = null
    private var pantalla: VirtualDisplay? = null
    private var lectorPantalla: ImageReader? = null
    private var camara: CameraDevice? = null
    private var sesion: CameraCaptureSession? = null
    private var lectorCamara: ImageReader? = null
    private var manos: HandLandmarker? = null
    private var rotacion = 270
    private val gesto = Gesto()
    private var enMano: ByteArray? = null
    /** Lo real que está abierto (página, archivo, texto), si la app lo compartió con JARVIS como asistente. */
    @Volatile private var agarre: Agarre? = null
    @Volatile private var soltarAlLlegar = false
    private val arrastre by lazy { Arrastre(this) }
    private var procesando = false
    private var auto = false
    @Volatile private var manoVista = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_TERMINAR) { stopSelf(); return START_NOT_STICKY }
        val codigo = intent?.getIntExtra(EXTRA_CODIGO, 0) ?: 0
        val datos: Intent? = intent?.getParcelableExtra(EXTRA_DATOS, Intent::class.java)
        auto = intent?.getBooleanExtra(EXTRA_AUTO, false) == true
        val conCaptura = codigo == Activity.RESULT_OK && datos != null
        if (activo || (!auto && !conCaptura)) { if (!activo) stopSelf(); return START_NOT_STICKY }
        crearCanal()
        try {
            startForeground(NOTIF, notificacion("Muestre la palma y ciérrela para agarrar lo que tiene abierto"),
                if (conCaptura) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                else ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } catch (e: Exception) {
            Registro.anotar(this, parte, "ERROR al encender: ${e.javaClass.simpleName}: ${e.message}"); stopSelf(); return START_NOT_STICKY
        }
        activo = true
        hilo = HandlerThread("jarvis-gestos").also { it.start(); bg = Handler(it.looper) }
        bg?.post {
            try {
                if (conCaptura) iniciarPantalla(codigo, datos!!)
                manos = HandLandmarker.createFromOptions(this, HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("modelos_mano/hand_landmarker.task").setDelegate(Delegate.CPU).build())
                    .setRunningMode(RunningMode.VIDEO).setNumHands(1)
                    .setMinHandDetectionConfidence(0.5f).setMinTrackingConfidence(0.5f).build())
                iniciarCamara()
                Registro.anotar(this, parte, if (auto) "Gestos siempre listos: cámara encendida" else "Gestos ENCENDIDOS")
            } catch (e: Throwable) {
                Registro.anotar(this, parte, "ERROR al preparar: ${e.javaClass.simpleName}: ${e.message}")
                main.post { if (!auto) Toast.makeText(this, "No se pudieron encender los gestos.", Toast.LENGTH_LONG).show(); stopSelf() }
            }
        }
        // Con «modo gestos» por voz se apaga a los 10 minutos; en «siempre listos» se apaga al apagar la pantalla.
        if (!auto) main.postDelayed({ Registro.anotar(this, parte, "Gestos apagados solos (10 minutos)"); stopSelf() }, 10 * 60_000L)
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------ pantalla

    private fun iniciarPantalla(codigo: Int, datos: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = mpm.getMediaProjection(codigo, datos) ?: throw IllegalStateException("sin permiso de captura")
        proyeccion = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { if (auto) { proyeccion = null; Registro.anotar(this@GestosService, parte, "Captura de pantalla detenida; sigo con la cámara") } else stopSelf() } }
        }, bg)
        val m = resources.displayMetrics
        // Media resolución: alcanza para verla en la PC y gasta menos.
        val w = m.widthPixels / 2 * 2 / 2; val h = m.heightPixels / 2 * 2 / 2
        lectorPantalla = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        pantalla = p.createVirtualDisplay("jarvis-gestos", w, h, m.densityDpi / 2,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, lectorPantalla!!.surface, null, bg)
    }

    private fun capturarPantalla(): ByteArray? {
        val img = lectorPantalla?.acquireLatestImage() ?: return null
        img.use {
            val pl = it.planes[0]
            val anchoFila = pl.rowStride / pl.pixelStride
            val b = Bitmap.createBitmap(anchoFila, it.height, Bitmap.Config.ARGB_8888)
            b.copyPixelsFromBuffer(pl.buffer)
            val recorte = Bitmap.createBitmap(b, 0, 0, it.width, it.height)
            return ByteArrayOutputStream().also { o -> recorte.compress(Bitmap.CompressFormat.JPEG, 88, o) }.toByteArray()
        }
    }

    // ------------------------------------------------------------ cámara

    @SuppressLint("MissingPermission")
    private fun iniciarCamara() {
        val cm = getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT }
            ?: cm.cameraIdList.first()
        val ch = cm.getCameraCharacteristics(id)
        // MediaPipe gira la imagen en sentido contrario al de la orientación del sensor: con 270 quedaba
        // dada vuelta (la tarjeta se movía al revés de la mano). 360 − sensor la deja derecha.
        rotacion = (360 - (ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270)) % 360
        val tam = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(ImageFormat.YUV_420_888)
            .filter { it.width <= 640 }.maxByOrNull { it.width * it.height } ?: Size(640, 480)
        lectorCamara = ImageReader.newInstance(tam.width, tam.height, ImageFormat.YUV_420_888, 2).also { r ->
            r.setOnImageAvailableListener({ rd ->
                val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
                if (procesando) { img.close(); return@setOnImageAvailableListener }
                procesando = true
                try { analizar(img) } catch (e: Throwable) { } finally { img.close(); procesando = false }
            }, bg)
        }
        cm.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) {
                camara = d
                val sup = lectorCamara!!.surface
                d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(sup)),
                    Executor { bg?.post(it) }, object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            sesion = s
                            val req = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(sup)
                                // ~10 cuadros por segundo alcanzan para los gestos y gastan menos batería.
                                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, android.util.Range(10, 15))
                            }.build()
                            try { s.setRepeatingRequest(req, null, bg) } catch (_: Exception) {}
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) { main.post { stopSelf() } }
                    }))
            }
            // Otra app tomó la cámara (la de fotos, una videollamada): los gestos se apartan y vuelven al próximo desbloqueo.
            override fun onDisconnected(d: CameraDevice) { d.close(); camara = null; main.post { stopSelf() } }
            override fun onError(d: CameraDevice, error: Int) { d.close(); camara = null; Registro.anotar(this@GestosService, parte, "ERROR de cámara $error") }
        }, bg)
    }

    private var ultimoCuadro = 0L

    private fun analizar(img: Image) {
        val ahora = System.currentTimeMillis()
        // Sin mano a la vista se mira ~6 veces por segundo (gasta menos); con mano, ~11.
        if (ahora - ultimoCuadro < (if (manoVista) 90 else 160)) return
        ultimoCuadro = ahora
        val bmp = Yuv.aBitmap(img)
        val res = manos?.detectForVideo(BitmapImageBuilder(bmp).build(),
            ImageProcessingOptions.builder().setRotationDegrees(rotacion).build(), ahora) ?: return
        val puntos = res.landmarks().firstOrNull()?.map { floatArrayOf(it.x(), it.y()) }
        manoVista = puntos != null
        val evento = gesto.paso(puntos, ahora)
        // Mientras el puño está cerrado, la tarjeta sigue a la palma (punto 9). La cámara de adelante se ve en espejo.
        if (enMano != null && puntos != null && puntos.size > 9) arrastre.mover(1f - puntos[9][0], puntos[9][1])
        when (evento) {
            Gesto.Evento.AGARRAR -> {
                Registro.anotar(this, parte, "Puño: agarrar")
                // Si recién mantuvo Inicio, se lleva lo que Android dio en ese momento (el contenido real).
                Agarre.tomarPreparado()?.let { (a, img) ->
                    enMano = img ?: capturarPantalla() ?: ByteArray(0)
                    agarre = a; soltarAlLlegar = false
                    vibrar(40)
                    arrastre.mostrar(enMano?.takeIf { it.isNotEmpty() }, a?.descripcion ?: "Captura de pantalla")
                    refrescar("✊ Agarrado. Abra la mano para soltarlo en la computadora")
                    return
                }
                enMano = capturarPantalla() ?: ByteArray(0)
                agarre = null; soltarAlLlegar = false
                vibrar(40)
                val sinAsistente = !Agarre.esAsistente(this)
                arrastre.mostrar(enMano?.takeIf { it.isNotEmpty() }, if (sinAsistente && enMano?.isEmpty() == true) "Para llevarlo, elija a JARVIS como asistente del teléfono" else "Agarrando…")
                refrescar("✊ Agarrado. Abra la mano para soltarlo en la computadora")
                // Se pregunta a la app en pantalla qué tiene abierto; mientras tanto la captura queda de respaldo.
                Agarre.alCapturar = { jpeg -> if (enMano?.isEmpty() == true) { enMano = jpeg; arrastre.imagen(jpeg) } }
                Agarre.pedir(this) { a ->
                    agarre = a
                    if (a != null || !sinAsistente) arrastre.texto(a?.descripcion ?: "Captura de pantalla")
                    if (soltarAlLlegar) { soltarAlLlegar = false; enviar() }
                }
                // Si Android no contesta en 3 s, se sigue con lo que haya (para que soltar nunca quede colgado).
                main.postDelayed({ Agarre.cancelar() }, 3_000)
            }
            Gesto.Evento.SOLTAR -> {
                if (enMano == null) return
                Registro.anotar(this, parte, "Mano abierta: soltar (${if (Agarre.pendiente()) "esperando lo agarrado" else "envío ya"})")
                vibrar(80)
                arrastre.lanzar()
                // Si Android todavía no contestó qué había abierto, se espera un momento.
                if (Agarre.pendiente()) soltarAlLlegar = true else enviar()
            }
            Gesto.Evento.VENCIDO -> { enMano = null; agarre = null; arrastre.quitar(); refrescar("Soltado sin enviar (pasaron 20 s)") }
            null -> {}
        }
    }

    private fun enviar() {
        val datos = enMano ?: return
        val a = agarre
        enMano = null; agarre = null
        if (Puente.emparejados(this) == 0) { main.post { Toast.makeText(this, "Primero empareje la computadora (Ajustes › Computadora).", Toast.LENGTH_LONG).show() }; return }
        if (a == null && datos.isEmpty()) {
            val esAsis = Agarre.esAsistente(this)
            Registro.anotar(this, parte, "Soltado sin nada (JARVIS asistente: ${if (esAsis) "sí" else "no"})")
            val aviso = if (esAsis) "Android no me dejó ver esa pantalla. Mantenga apretado Inicio antes de cerrar el puño, o acepte «Empezar» al desbloquear para llevar la imagen."
                else "No pude tomar nada: elija a JARVIS como asistente del teléfono (Ajustes › Apps › Apps predeterminadas › Asistente digital)."
            main.post { Toast.makeText(this, aviso, Toast.LENGTH_LONG).show() }
            refrescar(if (esAsis) "Android no me dejó ver esa pantalla" else "No pude tomar nada (¿JARVIS es el asistente del teléfono?)")
            return
        }
        if (!Puente.encendido) Puente.encender(this)
        val hora = SimpleDateFormat("HHmmss", Locale.US).format(Date())
        val que = try {
            when (a) {
                is Agarre.Enlace -> { Puente.enviarEnlace(a.url, a.titulo); "página" }
                is Agarre.Texto -> { Puente.enviarTextoGesto(a.texto); "texto" }
                is Agarre.Archivo -> if (Puente.enviarArchivo(this, a.uri, "Gesto_" + a.nombre)) "archivo" else null
                else -> null
            }
        } catch (e: Exception) { Registro.anotar(this, parte, "ERROR al soltar ${a?.javaClass?.simpleName}: ${e.javaClass.simpleName}"); null }
            ?: if (datos.isNotEmpty()) { Puente.enviarBytes(this, "Gesto_Tel_$hora.jpg", datos); "captura" } else null
        Registro.anotar(this, parte, "Soltado en la computadora: ${que ?: "nada"}")
        refrescar(when {
            que == null -> "No había nada para soltar"
            Puente.pcConectada() -> "✓ " + mapOf("página" to "Página", "texto" to "Texto", "archivo" to "Archivo", "captura" to "Captura")[que] + " en la computadora"
            else -> "Listo: aparecerá cuando abra la página de gestos en la computadora"
        })
    }

    private fun vibrar(ms: Long) = try {
        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (_: Exception) {}

    // ------------------------------------------------------------ notificación

    private fun crearCanal() = getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CANAL, "Gestos con la mano", NotificationManager.IMPORTANCE_LOW))

    private fun notificacion(texto: String): Notification {
        val terminar = PendingIntent.getService(this, 7, Intent(this, GestosService::class.java).setAction(ACCION_TERMINAR), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CANAL).setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("JARVIS · gestos activos").setContentText(texto).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Terminar", terminar).build()).build()
    }

    private fun refrescar(texto: String) = getSystemService(NotificationManager::class.java).notify(NOTIF, notificacion(texto))

    override fun onDestroy() {
        activo = false
        arrastre.quitar()
        main.removeCallbacksAndMessages(null)
        val h = bg
        h?.post {
            try { sesion?.close() } catch (_: Exception) {}
            try { camara?.close() } catch (_: Exception) {}
            try { lectorCamara?.close() } catch (_: Exception) {}
            try { pantalla?.release() } catch (_: Exception) {}
            try { lectorPantalla?.close() } catch (_: Exception) {}
            try { proyeccion?.stop() } catch (_: Exception) {}
            try { manos?.close() } catch (_: Exception) {}
            hilo?.quitSafely()
        }
        Registro.anotar(this, parte, "Gestos apagados")
        super.onDestroy()
    }

    companion object {
        const val CANAL = "gestos"
        const val NOTIF = 21
        const val ACCION_TERMINAR = "com.jarvis.asistente.GESTOS_TERMINAR"
        const val EXTRA_CODIGO = "codigo"
        const val EXTRA_DATOS = "datos"
        const val EXTRA_AUTO = "auto"

        fun siempreListos(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE).getBoolean("gestos_auto", true)
        fun setSiempreListos(ctx: Context, si: Boolean) {
            ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE).edit().putBoolean("gestos_auto", si).apply()
            if (si) autoIniciar(ctx) else terminar(ctx)
        }

        /** Gestos sin decir nada: al desbloquear el teléfono, si hay una computadora emparejada, la cámara queda mirando. */
        fun autoIniciar(ctx: Context) {
            if (activo || !siempreListos(ctx)) return
            if (Puente.emparejados(ctx) == 0) return
            if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
            if (!android.provider.Settings.canDrawOverlays(ctx)) return
            if (!Puente.encendido) Puente.encender(ctx)
            try {
                ctx.startActivity(Intent(ctx, GestosActivity::class.java).putExtra(EXTRA_AUTO, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_HISTORY))
            } catch (e: Exception) { Registro.anotar(ctx, "Gestos", "No pude encender los gestos solos: ${e.javaClass.simpleName}") }
        }
        @Volatile var activo = false; private set

        fun terminar(ctx: Context) { if (activo) ctx.startService(Intent(ctx, GestosService::class.java).setAction(ACCION_TERMINAR)) }
    }
}
