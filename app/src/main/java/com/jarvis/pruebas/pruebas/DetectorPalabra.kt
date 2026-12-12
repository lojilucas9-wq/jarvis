package com.jarvis.pruebas.pruebas

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.nio.FloatBuffer
import kotlin.concurrent.thread

/**
 * Detector de palabra clave basado en openWakeWord (modelos ONNX).
 * Procesa audio de 16 kHz en bloques de 80 ms (1280 muestras) totalmente en el teléfono.
 * El audio se descarta tras analizarlo: no se graba ni se envía.
 */
class DetectorPalabra(ctx: Context, modelo: String = MODELO_HEY) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val opciones = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1); setInterOpNumThreads(1) }
    private val mel = env.createSession(ctx.assets.open("oww/melspectrogram.onnx").readBytes(), opciones)
    private val emb = env.createSession(ctx.assets.open("oww/embedding_model.onnx").readBytes(), opciones)
    private val wake = env.createSession(ctx.assets.open("oww/$modelo").readBytes(), opciones)
    private val melIn = mel.inputNames.first()
    private val embIn = emb.inputNames.first()
    private val wakeIn = wake.inputNames.first()

    private val raw = FloatArray(BLOQUE + 480)
    private val melBuf = ArrayDeque<FloatArray>().apply { repeat(76) { addLast(FloatArray(32) { 1f }) } }
    private val feats = ArrayDeque<FloatArray>()

    /** Devuelve la puntuación (0..1) de que se haya dicho la palabra clave en este bloque. */
    fun procesar(bloque: ShortArray): Float {
        System.arraycopy(raw, BLOQUE, raw, 0, 480)
        for (i in 0 until BLOQUE) raw[480 + i] = bloque[i].toFloat()

        OnnxTensor.createTensor(env, FloatBuffer.wrap(raw), longArrayOf(1, raw.size.toLong())).use { t ->
            mel.run(mapOf(melIn to t)).use { r ->
                val out = r.get(0) as OnnxTensor
                val fb = out.floatBuffer
                val filas = fb.remaining() / 32
                for (f in 0 until filas) {
                    val fila = FloatArray(32) { fb.get() / 10f + 2f }
                    melBuf.addLast(fila)
                }
            }
        }
        while (melBuf.size > 970) melBuf.removeFirst()

        val ventana = FloatArray(76 * 32)
        val desde = melBuf.size - 76
        for (i in 0 until 76) System.arraycopy(melBuf[desde + i], 0, ventana, i * 32, 32)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(ventana), longArrayOf(1, 76, 32, 1)).use { t ->
            emb.run(mapOf(embIn to t)).use { r ->
                val fb = (r.get(0) as OnnxTensor).floatBuffer
                val v = FloatArray(96) { fb.get() }
                feats.addLast(v)
            }
        }
        while (feats.size > 120) feats.removeFirst()
        if (feats.size < 16) return 0f

        val entrada = FloatArray(16 * 96)
        val ini = feats.size - 16
        for (i in 0 until 16) System.arraycopy(feats[ini + i], 0, entrada, i * 96, 96)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(entrada), longArrayOf(1, 16, 96)).use { t ->
            wake.run(mapOf(wakeIn to t)).use { r ->
                return (r.get(0) as OnnxTensor).floatBuffer.get(0)
            }
        }
    }

    override fun close() {
        mel.close(); emb.close(); wake.close(); opciones.close()
    }

    companion object {
        const val BLOQUE = 1280
        const val MODELO_HEY = "hey_jarvis_v0.1.onnx"
        const val MODELO_PROPIO = "jarvis_es.onnx"
        fun hayPropio(ctx: Context) = ctx.assets.list("oww")?.contains(MODELO_PROPIO) == true
    }
}

/** Captura el micrófono y pasa cada bloque al detector, en un hilo propio. */
class Escucha(
    private val ctx: Context,
    private val umbral: Float = 0.5f,
    private val alDetectar: (Float) -> Unit,
    private val alBloque: (Float, Int) -> Unit = { _, _ -> },
    private val fuente: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION,
    private val modelo: String = DetectorPalabra.MODELO_HEY,
) {
    @Volatile private var activa = false
    @Volatile var bloques = 0L
        private set

    @SuppressLint("MissingPermission")
    fun iniciar() {
        if (activa) return
        activa = true
        thread(name = "escucha-jarvis") {
            val detector = DetectorPalabra(ctx, modelo)
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(fuente, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, DetectorPalabra.BLOQUE * 4))
            val buf = ShortArray(DetectorPalabra.BLOQUE)
            var ultima = 0L
            try {
                rec.startRecording()
                while (activa) {
                    var leidos = 0
                    while (leidos < buf.size && activa) {
                        val n = rec.read(buf, leidos, buf.size - leidos)
                        if (n <= 0) break
                        leidos += n
                    }
                    if (leidos < buf.size) continue
                    bloques++
                    val s = detector.procesar(buf)
                    var pico = 0
                    for (v in buf) { val a = kotlin.math.abs(v.toInt()); if (a > pico) pico = a }
                    alBloque(s, pico)
                    val ahora = System.currentTimeMillis()
                    if (s >= umbral && ahora - ultima > 2000) {
                        ultima = ahora
                        alDetectar(s)
                    }
                }
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
                detector.close()
            }
        }
    }

    fun detener() { activa = false }
}
