package com.jarvis.asistente.grabar

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.jarvis.asistente.util.Registro
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor

/** Video por voz: empieza a grabar enseguida; se corta al tocar la pantalla, al salir o al cumplirse el tiempo pedido. */
class VideoActivity : Activity(), TextureView.SurfaceTextureListener {
    private val parte = "Video"
    private lateinit var vista: TextureView
    private lateinit var cartel: TextView
    private val main = Handler(Looper.getMainLooper())
    private var hilo: HandlerThread? = null
    private var cam: Handler? = null
    private var device: CameraDevice? = null
    private var sesion: CameraCaptureSession? = null
    private var rec: MediaRecorder? = null
    private var fd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var tam = Size(1920, 1080)
    private var desde = 0L
    private var limite = MAX_SEG
    private var terminado = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activa = true
        limite = intent.getIntExtra(EXTRA_SEGUNDOS, 0).let { if (it in 1..MAX_SEG) it else MAX_SEG }
        val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); setOnClickListener { terminar(null) } }
        vista = TextureView(this)
        raiz.addView(vista, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        cartel = TextView(this).apply { setTextColor(Color.parseColor("#E9B949")); textSize = 22f; gravity = Gravity.CENTER; setShadowLayer(12f, 0f, 0f, Color.BLACK); setPadding(0, 0, 0, 160) }
        raiz.addView(cartel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(raiz)
        hilo = HandlerThread("jarvis-video").also { it.start(); cam = Handler(it.looper) }
        vista.surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = abrir(st)
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    @SuppressLint("MissingPermission")
    private fun abrir(st: SurfaceTexture) {
        try {
            val cm = getSystemService(CameraManager::class.java)
            val selfie = intent.getBooleanExtra(EXTRA_SELFIE, false)
            val lado = if (selfie) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == lado } ?: cm.cameraIdList.first()
            val ch = cm.getCameraCharacteristics(id)
            val tamanos = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(MediaRecorder::class.java)
            tam = tamanos.firstOrNull { it.width == 1920 && it.height == 1080 } ?: tamanos.filter { it.width <= 1920 && it.width * 9 == it.height * 16 }.maxByOrNull { it.width } ?: tamanos.first()
            val ancho = vista.width
            vista.layoutParams = FrameLayout.LayoutParams(ancho, ancho * tam.width / tam.height, Gravity.CENTER)
            st.setDefaultBufferSize(tam.width, tam.height)
            prepararGrabador(ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90)
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { device = d; sesion(d, Surface(st), rec!!.surface) }
                override fun onDisconnected(d: CameraDevice) { main.post { terminar("otra app tomó la cámara") } }
                override fun onError(d: CameraDevice, error: Int) { main.post { terminar("error de cámara $error") } }
            }, cam)
        } catch (e: Exception) { terminar("${e.javaClass.simpleName}: ${e.message}") }
    }

    private fun prepararGrabador(giro: Int) {
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "JARVIS_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/JARVIS")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val u = contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IllegalStateException("sin archivo")
        uri = u
        val f = contentResolver.openFileDescriptor(u, "rw")!!.also { fd = it }
        rec = MediaRecorder(this).apply {
            setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setVideoSize(tam.width, tam.height); setVideoFrameRate(30); setVideoEncodingBitRate(14_000_000)
            setAudioSamplingRate(48_000); setAudioEncodingBitRate(128_000)
            setOrientationHint(giro)
            setOutputFile(f.fileDescriptor)
            prepare()
        }
    }

    private fun sesion(d: CameraDevice, previa: Surface, video: Surface) {
        val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(previa), OutputConfiguration(video)), Executor { cam?.post(it) },
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    sesion = s
                    try {
                        s.setRepeatingRequest(d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            addTarget(previa); addTarget(video)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        }.build(), null, cam)
                        main.post { if (!terminado) try { rec?.start(); desde = System.currentTimeMillis(); contar() } catch (e: Exception) { terminar("al empezar: ${e.message}") } }
                    } catch (e: Exception) { main.post { terminar("sesión: ${e.message}") } }
                }
                override fun onConfigureFailed(s: CameraCaptureSession) { main.post { terminar("no se pudo configurar la cámara") } }
            })
        try { d.createCaptureSession(cfg) } catch (e: Exception) { main.post { terminar("sesión: ${e.message}") } }
    }

    private fun contar() {
        if (terminado) return
        val s = ((System.currentTimeMillis() - desde) / 1000).toInt()
        if (s >= limite) { terminar(null); return }
        cartel.text = "● %d:%02d\nToque la pantalla para terminar".format(s / 60, s % 60)
        main.postDelayed({ contar() }, 500)
    }

    private fun terminar(error: String?) {
        if (terminado) return
        terminado = true
        var ok = desde > 0
        if (ok) try { rec?.stop() } catch (_: Exception) { ok = false } // muy corto: el archivo no sirve
        soltar()
        uri?.let { u ->
            try {
                if (ok) contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) else contentResolver.delete(u, null, null)
            } catch (_: Exception) {}
        }
        Registro.anotar(this, parte, if (error != null) "ERROR: $error" else if (ok) "Guardado en Películas/JARVIS (${(System.currentTimeMillis() - desde) / 1000} s)" else "Cancelado")
        android.widget.Toast.makeText(this, if (ok) "Video guardado en la galería, señor." else "No se grabó el video.", android.widget.Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun soltar() {
        try { sesion?.close() } catch (_: Exception) {}
        try { device?.close() } catch (_: Exception) {}
        try { rec?.release() } catch (_: Exception) {}
        try { fd?.close() } catch (_: Exception) {}
        sesion = null; device = null; rec = null; fd = null
    }

    override fun onPause() { super.onPause(); terminar(null) }

    override fun onDestroy() {
        activa = false
        main.removeCallbacksAndMessages(null)
        soltar(); hilo?.quitSafely()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SEGUNDOS = "segundos"
        const val EXTRA_SELFIE = "selfie"
        const val MAX_SEG = 600
        /** Mientras graba, JARVIS no abre el reconocedor: le sacaría el micrófono al video. */
        @Volatile var activa = false; private set
    }
}
