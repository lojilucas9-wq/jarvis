package com.jarvis.asistente.voz

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.nio.FloatBuffer

/**
 * Detector de «Jarvis» basado en openWakeWord, con el modelo propio entrenado con la voz del usuario.
 * Procesa audio de 16 kHz en bloques de 80 ms (1280 muestras) totalmente en el teléfono.
 * El audio se descarta tras analizarlo: no se graba ni se envía.
 */
class Detector(ctx: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val opciones = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1); setInterOpNumThreads(1) }
    private val mel = env.createSession(ctx.assets.open("oww/melspectrogram.onnx").readBytes(), opciones)
    private val emb = env.createSession(ctx.assets.open("oww/embedding_model.onnx").readBytes(), opciones)
    private val wake = env.createSession(ctx.assets.open("oww/jarvis_es.onnx").readBytes(), opciones)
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
        /** Umbral elegido en la prueba 3 con el modelo entrenado con la voz del usuario. */
        const val UMBRAL = 0.4f
    }
}
