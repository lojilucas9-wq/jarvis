package com.jarvis.pruebas.voz

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/** Android exige que un asistente declare un reconocedor. En esta prueba no reconoce nada. */
class JarvisRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }
    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
