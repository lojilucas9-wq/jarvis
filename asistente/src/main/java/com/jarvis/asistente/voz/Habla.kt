package com.jarvis.asistente.voz

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.asistente.modelos.Modelos
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Voz de JARVIS. Opcional: Gemini (frases guardadas y, si queda cuota, frases nuevas). Principal: Piper «Dave» con sherpa-onnx, sin internet. Respaldo: la voz del
 * sistema, si Dave no está descargada o falla. Es un módulo intercambiable (decisión 4 de la Fase 1).
 * [decir] bloquea hasta terminar de hablar: llamarla fuera del hilo principal.
 */
object Habla {
    private var dave: OfflineTts? = null
    /** Qué modelo Piper está cargado ("dave" o "propia"): si el señor cambia de voz, se recarga. */
    private var cargada = ""
    private var sistema: TextToSpeech? = null

    /** Respuestas a «Jarvis», con el estilo de un mayordomo británico. Cortas para no demorar. */
    val SALUDOS = listOf("Sí, señor.", "Dígame, señor.", "A sus órdenes, señor.", "¿Sí, señor?")
    private val saludosListos = HashMap<String, Pair<FloatArray, Int>>()

    /**
     * Genera de antemano los saludos con la voz Dave para que suenen al instante.
     * Devuelve false si Dave no está disponible (entonces se usa el pitido).
     */
    @Synchronized
    fun prepararSaludos(ctx: Context): Boolean {
        app = ctx.applicationContext
        val todos = SALUDOS + com.jarvis.asistente.ordenes.Frases.SALUDOS_DEL_MOMENTO
        if (todos.all { it in saludosListos }) return true
        if (!Modelos.instalado(ctx, Modelos.Modelo.VOZ_DAVE)) return false
        return try {
            val tts = piper(ctx)
            todos.forEach { t -> val g = tts.generate(t, sid = 0, speed = 1.0f); saludosListos[t] = g.samples to g.sampleRate }
            true
        } catch (_: Throwable) { false }
    }

    /** Contexto de la app, para saber qué voz eligió el señor. */
    @Volatile private var app: Context? = null

    /** Frase ya guardada con la voz de Gemini (si es la elegida). */
    private fun deGemini(texto: String): ShortArray? {
        val c = app ?: return null
        return if (VozGemini.activa(c)) VozGemini.enCache(c, texto) else null
    }

    /** Dice un saludo al azar ya preparado. Devuelve false si no hay ninguno listo. */
    fun saludo(): Boolean {
        app?.let { c -> if (VozPropia.activa(c)) SALUDOS.shuffled().firstNotNullOfOrNull { VozPropia.audio(c, it) }?.let { (m, f) -> reproducirPcm(m, f); return true } }
        SALUDOS.shuffled().firstNotNullOfOrNull { deGemini(it) }?.let { reproducirPcm(it, VozGemini.FRECUENCIA); return true }
        val (m, f) = synchronized(this) { SALUDOS.mapNotNull { saludosListos[it] }.randomOrNull() } ?: return false
        reproducir(m, f)
        return true
    }

    /** Dice una frase ya preparada (por ejemplo «Buenas noches, señor.»). false si no está lista. */
    fun preparada(texto: String): Boolean {
        app?.let { c -> if (VozPropia.activa(c)) VozPropia.audio(c, texto)?.let { (m, f) -> reproducirPcm(m, f); return true } }
        deGemini(texto)?.let { reproducirPcm(it, VozGemini.FRECUENCIA); return true }
        val (m, f) = synchronized(this) { saludosListos[texto] } ?: return false
        reproducir(m, f)
        return true
    }

    /** Devuelve qué voz se usó. */
    @Synchronized
    fun decir(ctx: Context, texto: String): String {
        app = ctx.applicationContext
        if (VozPropia.activa(ctx)) VozPropia.partes(ctx, texto)?.let { l -> l.forEach { (m, f) -> reproducirPcm(m, f) }; return "propia" }
        // Con la voz entrenada del señor no se mezcla Gemini: lo no grabado lo dice su voz Piper.
        if (VozGemini.activa(ctx) && !VozPropia.piperActiva(ctx)) {
            val pcm = VozGemini.enCache(ctx, texto)
                ?: if (VozGemini.tambienNuevas(ctx)) VozGemini.generar(ctx, texto, 5_000) else null
            if (pcm != null) { reproducirPcm(pcm, VozGemini.FRECUENCIA); return "Gemini" }
        }
        if (Modelos.instalado(ctx, Modelos.Modelo.VOZ_DAVE)) {
            try {
                val tts = piper(ctx)
                val g = tts.generate(texto, sid = 0, speed = 1.0f)
                reproducir(g.samples, g.sampleRate)
                return if (cargada == "propia") "Piper propia" else "Dave"
            } catch (_: Throwable) {
                dave = null
            }
        }
        decirSistema(ctx, texto)
        return "sistema"
    }

    /** El modelo Piper a usar: la voz Piper entrenada con el timbre del señor, si la eligió; si no, Dave. */
    private fun piper(ctx: Context): OfflineTts {
        val quiere = if (VozPropia.piperActiva(ctx)) "propia" else "dave"
        if (dave != null && cargada != quiere) {
            try { dave?.release() } catch (_: Throwable) {}
            dave = null; saludosListos.clear()
        }
        return dave ?: cargarDave(ctx, quiere == "propia").also { dave = it; cargada = quiere }
    }

    private fun cargarDave(ctx: Context, propia: Boolean = false): OfflineTts {
        val d = Modelos.dirVoz(ctx)
        val dirModelo = if (propia) VozPropia.dirPiper(ctx) else d
        val modelo = dirModelo.listFiles { f -> f.name.endsWith(".onnx") }?.firstOrNull()?.absolutePath
            ?: throw IllegalStateException("sin modelo de voz")
        // La voz propia reutiliza los datos de pronunciación (espeak-ng) que vienen con Dave.
        val mc = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = modelo, tokens = File(dirModelo, "tokens.txt").absolutePath,
                dataDir = File(d, "espeak-ng-data").absolutePath),
            numThreads = 4)
        return OfflineTts(null, OfflineTtsConfig(model = mc))
    }

    private fun reproducir(muestras: FloatArray, frecuencia: Int) =
        reproducirPcm(ShortArray(muestras.size) { (muestras[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }, frecuencia)

    private fun reproducirPcm(pcm: ShortArray, frecuencia: Int) {
        val t = AudioTrack.Builder()
            .setAudioAttributes(atributos())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(frecuencia).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(maxOf(pcm.size * 2, 4)).build()
        try {
            t.write(pcm, 0, pcm.size)
            t.play()
            Thread.sleep(pcm.size * 1000L / frecuencia + 200)
            t.stop()
        } finally { t.release() }
    }

    /** Con el auricular Bluetooth abierto, la voz va por el canal de llamada (si no, no se oiría en el auricular). */
    private fun atributos(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(if (Auricular.abierto) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private fun decirSistema(ctx: Context, texto: String) {
        val listo = CountDownLatch(1)
        val tts = sistema ?: run {
            val inicio = CountDownLatch(1)
            val nuevo = TextToSpeech(ctx.applicationContext) { inicio.countDown() }
            inicio.await(5, TimeUnit.SECONDS)
            nuevo.language = Locale.forLanguageTag("es-AR")
            sistema = nuevo
            nuevo
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = listo.countDown()
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) = listo.countDown()
        })
        tts.setAudioAttributes(atributos())
        tts.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
        listo.await(20, TimeUnit.SECONDS)
    }

    fun liberar() {
        synchronized(this) {
            dave?.release(); dave = null
            saludosListos.clear()
            sistema?.shutdown(); sistema = null
        }
    }
}
