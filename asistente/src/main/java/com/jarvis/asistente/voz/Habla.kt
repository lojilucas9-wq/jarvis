package com.jarvis.asistente.voz

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.asistente.modelos.Modelos
import com.jarvis.asistente.util.Registro
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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
    /** Se lee sin esperar el candado de [Habla]: mientras Dave carga, un saludo pedido no debe quedar trabado. */
    private val saludosListos = ConcurrentHashMap<String, Pair<ShortArray, Int>>()
    /** De qué voz son los saludos listos. */
    private var vozSaludos = ""

    /**
     * Genera de antemano los saludos con la voz Dave para que suenen al instante.
     * Quedan guardados en el teléfono: la primera vez se generan (varios segundos); las siguientes se leen al momento.
     * Devuelve false si Dave no está disponible (entonces se usa el pitido).
     */
    @Synchronized
    fun prepararSaludos(ctx: Context): Boolean {
        app = ctx.applicationContext
        val todos = SALUDOS + com.jarvis.asistente.ordenes.Frases.SALUDOS_DEL_MOMENTO
        if (!Modelos.instalado(ctx, Modelos.Modelo.VOZ_DAVE)) return false
        return try {
            val propia = VozPropia.piperActiva(ctx)
            val voz = "${if (propia) "propia" else "dave"}-${archivoVoz(ctx, propia).lastModified()}"
            if (voz != vozSaludos) { saludosListos.clear(); vozSaludos = voz }
            val raiz = File(ctx.filesDir, "saludos")
            raiz.listFiles()?.filter { it.name != voz }?.forEach { it.deleteRecursively() }
            val carpeta = File(raiz, voz).apply { mkdirs() }
            todos.filterNot { saludosListos.containsKey(it) }.forEach { t ->
                val archivo = File(carpeta, Integer.toHexString(t.hashCode()) + ".pcm")
                saludosListos[t] = leerSaludo(archivo) ?: piper(ctx).generate(t, sid = 0, speed = 1.0f)
                    .let { aPcm(it.samples) to it.sampleRate }.also { guardarSaludo(archivo, it) }
            }
            // Dave queda cargada para que la primera respuesta no demore; los saludos ya se pueden usar mientras tanto.
            piper(ctx)
            true
        } catch (_: Throwable) { false }
    }

    /** Formato: frecuencia (4 bytes) y muestras de 16 bits. null si no está o quedó cortado. */
    private fun leerSaludo(f: File): Pair<ShortArray, Int>? = try {
        val b = ByteBuffer.wrap(f.readBytes())
        val frecuencia = b.int
        ShortArray(b.remaining() / 2).also { b.asShortBuffer().get(it) }.takeIf { it.isNotEmpty() && frecuencia > 0 }?.let { it to frecuencia }
    } catch (_: Exception) { null }

    private fun guardarSaludo(f: File, s: Pair<ShortArray, Int>) {
        try {
            val b = ByteBuffer.allocate(4 + s.first.size * 2).putInt(s.second)
            b.asShortBuffer().put(s.first)
            val parcial = File(f.path + ".tmp")
            parcial.writeBytes(b.array())
            parcial.renameTo(f)
        } catch (_: Exception) {}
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
        val (m, f) = SALUDOS.mapNotNull { saludosListos[it] }.randomOrNull() ?: return false
        reproducirPcm(m, f)
        return true
    }

    /** Dice una frase ya preparada (por ejemplo «Buenas noches, señor.»). false si no está lista. */
    fun preparada(texto: String): Boolean {
        app?.let { c -> if (VozPropia.activa(c)) VozPropia.audio(c, texto)?.let { (m, f) -> reproducirPcm(m, f); return true } }
        deGemini(texto)?.let { reproducirPcm(it, VozGemini.FRECUENCIA); return true }
        val (m, f) = saludosListos[texto] ?: return false
        reproducirPcm(m, f)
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
            dave = null
        }
        return dave ?: cargarDave(ctx, quiere == "propia").also { dave = it; cargada = quiere }
    }

    private fun archivoVoz(ctx: Context, propia: Boolean): File =
        (if (propia) VozPropia.dirPiper(ctx) else Modelos.dirVoz(ctx)).listFiles { f -> f.name.endsWith(".onnx") }?.firstOrNull()
            ?: throw IllegalStateException("sin modelo de voz")

    private fun cargarDave(ctx: Context, propia: Boolean = false): OfflineTts {
        val d = Modelos.dirVoz(ctx)
        val dirModelo = if (propia) VozPropia.dirPiper(ctx) else d
        val modelo = archivoVoz(ctx, propia).absolutePath
        // La voz propia reutiliza los datos de pronunciación (espeak-ng) que vienen con Dave.
        val mc = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = modelo, tokens = File(dirModelo, "tokens.txt").absolutePath,
                dataDir = File(d, "espeak-ng-data").absolutePath),
            numThreads = 4)
        return OfflineTts(null, OfflineTtsConfig(model = mc))
    }

    private fun reproducir(muestras: FloatArray, frecuencia: Int) =
        reproducirPcm(aPcm(muestras), frecuencia)

    private fun aPcm(muestras: FloatArray) = ShortArray(muestras.size) { (muestras[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }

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
            // Queda anotado por dónde salió: si no se oye, el registro dice si fue el volumen, la salida o el sistema.
            val avance = t.playbackHeadPosition
            salida = nombreSalida(t.routedDevice) + if (avance == 0) ", NO SONÓ" else ""
            t.stop()
        } finally { t.release() }
    }

    /** Por dónde salió lo último que dijo («altavoz», «Bluetooth…»). */
    @Volatile var salida = ""; private set

    private fun nombreSalida(d: AudioDeviceInfo?) = when (d?.type) {
        null -> "salida desconocida"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "altavoz"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "auricular de llamadas"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> "auricular con cable"
        else -> "salida tipo ${d.type}"
    }

    /** Volumen multimedia, para el registro. */
    fun volumen(ctx: Context): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        return "${am.getStreamVolume(AudioManager.STREAM_MUSIC)}/${am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}"
    }

    /** Si el señor llama a JARVIS con el volumen multimedia en cero (o casi), lo sube al 40 % para que se lo oiga. */
    fun asegurarVolumen(ctx: Context) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val antes = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (antes * 100 > max * 6) return
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, max * 4 / 10, 0) } catch (_: Exception) {}
        Registro.anotar(ctx, "Voz", "El volumen multimedia estaba en $antes de $max; ahora ${volumen(ctx)}")
    }

    /**
     * Multimedia y no «asistente»: algunos sistemas le dan al asistente un volumen propio que no se ve y puede estar en cero.
     * Con el auricular Bluetooth abierto, la voz va por el canal de llamada (si no, no se oiría en el auricular).
     */
    private fun atributos(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(if (Auricular.abierto) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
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
            sistema?.shutdown(); sistema = null
        }
    }
}
