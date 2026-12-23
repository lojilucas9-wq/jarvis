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
    /** [dictado]: deja pausas más largas y pide puntuación al reconocedor (si la ofrece). */
    fun escuchar(dictado: Boolean = false, alTerminar: (texto: String?, error: Int?, ms: Long) -> Unit) {
        cancelar()
        val silencio = if (dictado) SILENCIO_DICTADO_MS else SILENCIO_MS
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
        // Fin de frase propio: el reconocedor a veces tarda 9–12 s en darse cuenta de que terminaste.
        // Si ya hay texto parcial y no cambia durante [SILENCIO_MS], se le pide cerrar y dar el resultado.
        var ultimoParcial = ""
        var cambioParcial = 0L
        val vigilante = object : Runnable {
            override fun run() {
                if (terminado) return
                if (ultimoParcial.isNotBlank() && System.currentTimeMillis() - cambioParcial > silencio) {
                    try { r.stopListening() } catch (_: Exception) {}
                    return
                }
                principal.postDelayed(this, 150)
            }
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) =
                if (ultimoParcial.isNotBlank()) fin(ultimoParcial, null) else fin(null, error)
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                fin(if (t.isNullOrBlank()) ultimoParcial.ifBlank { null } else t, null)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: return
                if (t != ultimoParcial) { ultimoParcial = t; cambioParcial = System.currentTimeMillis() }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, IDIOMA)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silencio)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silencio)
            if (dictado) putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        })
        principal.postDelayed(vigilante, 150)
        // Red de seguridad: si el reconocedor no responde, se cierra igual.
        principal.postDelayed({ if (ultimoParcial.isNotBlank()) fin(ultimoParcial, null) else fin(null, ERROR_TIEMPO) }, if (dictado) 90_000 else 15_000)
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
        /** Silencio tras la última palabra para dar la orden por terminada. */
        const val SILENCIO_MS = 1200L
        const val SILENCIO_DICTADO_MS = 2000L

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
