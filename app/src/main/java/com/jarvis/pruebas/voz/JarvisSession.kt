package com.jarvis.pruebas.voz

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.pruebas.util.Registro

/** Ventana que aparece al pulsar el botón de asistente. Solo anota que se abrió y si el móvil estaba bloqueado. */
class JarvisSession(ctx: Context) : VoiceInteractionSession(ctx) {
    private var texto: TextView? = null

    override fun onCreateContentView(): View {
        val caja = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E6101820"))
            setPadding(48, 96, 48, 96)
            gravity = Gravity.CENTER
        }
        texto = TextView(context).apply {
            setTextColor(Color.parseColor("#7FDBFF"))
            textSize = 20f
            gravity = Gravity.CENTER
        }
        caja.addView(texto)
        caja.setOnClickListener { finish() }
        return caja
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val km = context.getSystemService(KeyguardManager::class.java)
        val bloqueado = km?.isKeyguardLocked == true
        val msg = "Sesión de asistente abierta. Teléfono bloqueado: ${if (bloqueado) "sí" else "no"}"
        Registro.anotar(context, "P2", msg)
        texto?.text = "JARVIS (prueba)\n\n$msg\n\nToca para cerrar."
    }
}
