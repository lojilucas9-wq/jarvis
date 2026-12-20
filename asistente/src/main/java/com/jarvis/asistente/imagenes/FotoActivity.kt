package com.jarvis.asistente.imagenes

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
import android.graphics.ImageFormat
import android.media.AudioManager
import android.media.ImageReader
import android.media.MediaActionSound
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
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

/**
 * Cámara de JARVIS (foto por voz): muestra la imagen, cuenta 3-2-1 con pitidos, saca la foto,
 * la guarda en Imágenes/JARVIS y se cierra. Solo se abre con el teléfono desbloqueado.
 */
class FotoActivity : Activity(), TextureView.SurfaceTextureListener {
    private val parte = "Foto"
    private lateinit var vista: TextureView
    private lateinit var cartel: TextView
    private val main = Handler(Looper.getMainLooper())
    private var hiloCam: HandlerThread? = null
    private var cam: Handler? = null
    private var device: CameraDevice? = null
    private var sesion: CameraCaptureSession? = null
    private var lector: ImageReader? = null
    private var orientacionJpeg = 90
    private var tamPrevia = Size(1920, 1080)
    private var selfie = false
    private var terminado = false
    private var tono: ToneGenerator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        selfie = intent.getBooleanExtra(EXTRA_SELFIE, false)
        val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        vista = TextureView(this)
        raiz.addView(vista, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        cartel = TextView(this).apply {
            setTextColor(Color.parseColor("#E9B949")); textSize = 120f; gravity = Gravity.CENTER
            setShadowLayer(18f, 0f, 0f, Color.BLACK)
        }
        raiz.addView(cartel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(raiz)
        tono = try { ToneGenerator(AudioManager.STREAM_MUSIC, 80) } catch (_: Exception) { null }
        hiloCam = HandlerThread("jarvis-camara").also { it.start(); cam = Handler(it.looper) }
        vista.surfaceTextureListener = this
        // Por si algo se traba, la pantalla se cierra sola.
        main.postDelayed({ if (!terminado) cerrar("tiempo agotado") }, 20_000)
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { abrir(st) }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    @SuppressLint("MissingPermission")
    private fun abrir(st: SurfaceTexture) {
        try {
            val cm = getSystemService(CameraManager::class.java)
            val queremos = if (selfie) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == queremos }
                ?: cm.cameraIdList.first()
            val ch = cm.getCameraCharacteristics(id)
            val mapa = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
            // Foto: la más grande hasta ~13 MP (más rápido de guardar). Vista previa: misma proporción, hasta 1920.
            val jpegs = mapa.getOutputSizes(ImageFormat.JPEG).sortedByDescending { it.width.toLong() * it.height }
            val foto = jpegs.firstOrNull { it.width.toLong() * it.height <= 13_000_000L } ?: jpegs.first()
            val prop = foto.width.toFloat() / foto.height
            tamPrevia = mapa.getOutputSizes(SurfaceTexture::class.java)
                .filter { it.width <= 1920 && kotlin.math.abs(it.width.toFloat() / it.height - prop) < 0.02f }
                .maxByOrNull { it.width * it.height } ?: Size(1920, 1080)
            orientacionJpeg = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            main.post { ajustarVista() }
            st.setDefaultBufferSize(tamPrevia.width, tamPrevia.height)
            lector = ImageReader.newInstance(foto.width, foto.height, ImageFormat.JPEG, 1).also { r ->
                r.setOnImageAvailableListener({ rd ->
                    val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                    img.close()
                    guardar(bytes)
                }, cam)
            }
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { device = d; iniciarSesion(Surface(st)) }
                override fun onDisconnected(d: CameraDevice) { d.close(); device = null }
                override fun onError(d: CameraDevice, error: Int) { d.close(); device = null; main.post { cerrar("error de cámara $error") } }
            }, cam)
        } catch (e: Exception) {
            cerrar("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** La vista previa llega acostada (sensor apaisado): se ajusta el alto para que no se deforme. */
    private fun ajustarVista() {
        val ancho = vista.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val alto = (ancho * tamPrevia.width.toFloat() / tamPrevia.height).toInt()
        vista.layoutParams = FrameLayout.LayoutParams(ancho, alto, Gravity.CENTER)
    }

    private fun iniciarSesion(previa: Surface) {
        val d = device ?: return
        val r = lector ?: return
        val ejecutor = Executor { cam?.post(it) }
        val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
            listOf(OutputConfiguration(previa), OutputConfiguration(r.surface)), ejecutor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    sesion = s
                    val req = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(previa)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    }.build()
                    try { s.setRepeatingRequest(req, null, cam) } catch (e: Exception) { main.post { cerrar("vista previa: ${e.message}") }; return }
                    main.post { cuenta(3, previa) }
                }
                override fun onConfigureFailed(s: CameraCaptureSession) { main.post { cerrar("no se pudo configurar la cámara") } }
            })
        try { d.createCaptureSession(cfg) } catch (e: Exception) { main.post { cerrar("sesión: ${e.message}") } }
    }

    /** 3, 2, 1 con un pitido por número; después saca la foto. */
    private fun cuenta(n: Int, previa: Surface) {
        if (terminado) return
        if (n == 0) { cartel.text = ""; cam?.post { disparar(previa) }; return }
        cartel.text = n.toString()
        tono?.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        main.postDelayed({ cuenta(n - 1, previa) }, 1000)
    }

    private fun disparar(previa: Surface) {
        val d = device ?: return
        val s = sesion ?: return
        val r = lector ?: return
        try {
            val req = d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(r.surface)
                addTarget(previa)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                // La actividad está fija en vertical: la orientación de la foto es la del sensor.
                set(CaptureRequest.JPEG_ORIENTATION, orientacionJpeg)
                set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            }.build()
            s.capture(req, null, cam)
            try { MediaActionSound().play(MediaActionSound.SHUTTER_CLICK) } catch (_: Exception) {}
        } catch (e: Exception) {
            main.post { cerrar("disparo: ${e.message}") }
        }
    }

    private fun guardar(bytes: ByteArray) {
        try {
            val nombre = "JARVIS_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            val v = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, nombre)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/JARVIS")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v)
                ?: throw IllegalStateException("no se pudo crear el archivo")
            contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            v.clear(); v.put(MediaStore.Images.Media.IS_PENDING, 0)
            contentResolver.update(uri, v, null, null)
            Registro.anotar(this, parte, "Foto guardada en Imágenes/JARVIS (${bytes.size / 1024} KB${if (selfie) ", selfie" else ""})")
            main.post {
                cartel.textSize = 32f; cartel.text = "Foto guardada"
                main.postDelayed({ cerrar(null) }, 1200)
            }
        } catch (e: Exception) {
            main.post { cerrar("al guardar: ${e.javaClass.simpleName}: ${e.message}") }
        }
    }

    private fun cerrar(error: String?) {
        if (terminado) return
        terminado = true
        if (error != null) Registro.anotar(this, parte, "ERROR: $error")
        finish()
    }

    override fun onPause() {
        super.onPause()
        // Si el señor sale antes de tiempo, se suelta la cámara.
        if (!isFinishing) cerrar(null)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        try { sesion?.close() } catch (_: Exception) {}
        try { device?.close() } catch (_: Exception) {}
        try { lector?.close() } catch (_: Exception) {}
        tono?.release(); tono = null
        hiloCam?.quitSafely()
        super.onDestroy()
    }

    companion object { const val EXTRA_SELFIE = "selfie" }
}
