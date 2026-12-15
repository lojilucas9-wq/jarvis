package com.jarvis.asistente.despertador

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.graphics.drawable.GradientDrawable
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import com.jarvis.asistente.ui.Ondas
import com.jarvis.asistente.ui.Piezas
import com.jarvis.asistente.ui.Tema
import com.jarvis.asistente.servicio.JarvisService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pantalla de alarma, encima del bloqueo: hora grande, Posponer y Detener. */
class SonandoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Llegó desde un botón de la notificación: se hace eso y listo.
        if (procesar(intent?.action)) return

        val pz = Piezas(this)
        val respaldo = intent.getBooleanExtra(SonandoService.EXTRA_RESPALDO, false)
        window.decorView.setBackgroundColor(Tema.FONDO)
        window.insetsController?.setSystemBarsAppearance(0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF1A3260.toInt(), Tema.FONDO, Tema.FONDO))
            setPadding(pz.dp(26), pz.dp(48), pz.dp(26), pz.dp(36))
        }
        val ahora = Date()
        col.addView(pz.etiqueta((if (respaldo) "Alarma de respaldo · " else "Alarma · ") +
            SimpleDateFormat("EEEE d", Locale.forLanguageTag("es-AR")).format(ahora), Tema.ORO).apply { textSize = 12f; letterSpacing = 0.2f })
        col.addView(pz.texto(SimpleDateFormat("HH:mm", Locale.getDefault()).format(ahora), 92f, Tema.ORO, titulo = true).apply {
            includeFontPadding = false; gravity = Gravity.CENTER }, pz.lp(arriba = 14))
        col.addView(Ondas(this), LinearLayout.LayoutParams(pz.dp(230), pz.dp(230)).apply { topMargin = pz.dp(34) })
        col.addView(pz.texto(if (respaldo) "Por si se volvió a dormir, señor." else "Al detenerla, JARVIS le da los buenos días\ny le cuenta el clima.",
            15f, Tema.TEXTO_3).apply { gravity = Gravity.CENTER }, pz.lp(arriba = 28))
        col.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))
        col.addView(pz.botonOro("Detener") { procesar(SonandoService.ACCION_DETENER) }.apply { textSize = 20f },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, pz.dp(64)))
        col.addView(pz.botonBorde("Posponer 10 minutos", Tema.TEXTO) { procesar(SonandoService.ACCION_POSPONER) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, pz.dp(54)).apply { topMargin = pz.dp(12) })
        col.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(pz.dp(26), b.top + pz.dp(40), pz.dp(26), b.bottom + pz.dp(28)); ins
        }
        setContentView(col)
        SonandoService.alCambiar = { runOnUiThread { if (!SonandoService.sonando && !isFinishing) finish() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        procesar(intent.action)
    }

    private fun procesar(accion: String?): Boolean {
        if (accion != SonandoService.ACCION_DETENER && accion != SonandoService.ACCION_POSPONER) return false
        SonandoService.enviar(this, accion)
        // Al detener, JARVIS saluda: se arranca desde aquí porque la pantalla está visible
        // (Android solo deja abrir el micrófono si la app está a la vista).
        if (accion == SonandoService.ACCION_DETENER)
            JarvisService.despertar(this, intent?.getBooleanExtra(SonandoService.EXTRA_RESPALDO, false) ?: false)
        finish()
        return true
    }

    override fun onDestroy() {
        SonandoService.alCambiar = null
        super.onDestroy()
    }
}
