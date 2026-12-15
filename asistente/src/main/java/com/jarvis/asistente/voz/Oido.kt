package com.jarvis.asistente.voz

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Oído de JARVIS: el reconocedor de voz de Google que funciona sin conexión (probado en P4).
 * Se abre solo después de «Jarvis» y se cierra al detectar silencio. Debe usarse en el hilo principal.
 */
class Oido(private val ctx: Context) {
    private val principal = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var terminado = true

    /** Resultado: texto entendido (o null) y código de error de Android (o null). */
    fun escuchar(alTerminar: (texto: String?, error: Int?, ms: Long) -> Unit) {
        cancelar()
        val inicio = System.currentTimeMillis()
        terminado = false
        fun fin(t: String?, e: Int?) {
            if (terminado) return
            terminado = true
            principal.removeCallbacksAndMessages(null)
            rec?.destroy(); rec = null
            alTerminar(t, e, System.currentTimeMillis() - inicio)
        }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) { fin(null, ERROR_SIN_OFFLINE); return }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) = fin(null, error)
            override fun onResults(results: Bundle?) =
                fin(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim(), null)
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, IDIOMA)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        })
        // Red de seguridad: si el reconocedor no responde, se cierra igual.
        principal.postDelayed({ fin(null, ERROR_TIEMPO) }, 15_000)
    }

    fun cancelar() {
        principal.removeCallbacksAndMessages(null)
        terminado = true
        rec?.let { try { it.cancel() } catch (_: Exception) {}; it.destroy() }
        rec = null
    }

    companion object {
        /** Español de EE. UU.: es el que el POCO tiene instalado para uso sin conexión (P4). */
        const val IDIOMA = "es-US"
        const val ERROR_SIN_OFFLINE = -1
        const val ERROR_TIEMPO = -2

        fun describir(e: Int): String = when (e) {
            SpeechRecognizer.ERROR_NO_MATCH -> "no entendió palabras"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no escuchó a nadie hablar"
            SpeechRecognizer.ERROR_AUDIO -> "problema con el micrófono"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "reconocedor ocupado"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "falta permiso"
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
                "idioma no disponible sin conexión"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "pidió internet"
            ERROR_SIN_OFFLINE -> "el teléfono no ofrece reconocimiento sin conexión"
            ERROR_TIEMPO -> "el reconocedor no respondió en 15 s"
            else -> "error $e"
        }
    }
}
