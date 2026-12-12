package com.jarvis.pruebas.voz

import android.service.voice.VoiceInteractionService
import com.jarvis.pruebas.util.Registro

/** Servicio de asistente. Solo existe para comprobar si HyperOS deja elegir a JARVIS como asistente. */
class JarvisVoiceService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        Registro.anotar(this, "P2", "El sistema activó a JARVIS como servicio de asistente (onReady)")
    }
}
