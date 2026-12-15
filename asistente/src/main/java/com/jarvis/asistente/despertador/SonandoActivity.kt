package com.jarvis.asistente.despertador

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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

        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding((24 * d).toInt(), (48 * d).toInt(), (24 * d).toInt(), (48 * d).toInt())
        }
        col.addView(TextView(this).apply { text = "JARVIS"; textSize = 20f; gravity = Gravity.CENTER })
        col.addView(TextView(this).apply {
            text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()); textSize = 72f; gravity = Gravity.CENTER
        })
        col.addView(TextView(this).apply {
            text = if (intent.getBooleanExtra(SonandoService.EXTRA_RESPALDO, false)) "Alarma de respaldo" else "Buenos días, señor"
            textSize = 18f; gravity = Gravity.CENTER; setPadding(0, 0, 0, (32 * d).toInt())
        })
        col.addView(Button(this).apply { text = "Posponer 10 minutos"; isAllCaps = false; textSize = 18f
            setOnClickListener { procesar(SonandoService.ACCION_POSPONER) } })
        col.addView(Button(this).apply { text = "Detener"; isAllCaps = false; textSize = 22f
            setOnClickListener { procesar(SonandoService.ACCION_DETENER) } })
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
