package com.jarvis.pruebas.pruebas

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.TextView
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro

class Prueba3Activity : Activity() {
    private val id = "P3"
    private var escucha: Escucha? = null
    private var modo = ""
    private var detecciones = 0
    private var inicio = 0L
    @Volatile private var maxScore = 0f
    @Volatile private var actual = 0f
    private lateinit var estado: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val pitido = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val p = Pantalla(this, "Prueba 3 · Precisión de la palabra clave")
        p.texto("Qué hace: escucha con el micrófono y cuenta cuántas veces detecta la palabra clave. " +
            "Todo se procesa en el teléfono; el audio no se guarda.")
        p.texto("Importante: de momento solo existe un modelo gratuito para «Hey Jarvis» (entrenado en inglés). " +
            "Di «Hey Jarvis». Si esta prueba sale razonable, después entrenaremos uno para «JARVIS» a secas.",
            negrita = true)

        p.boton("0. Autodiagnóstico (el teléfono dice «Hey Jarvis» sin usar el micrófono)") { autodiagnostico() }
        p.texto("Empieza por aquí. Tarda unos 20 segundos. Si alguna puntuación de «Hey Jarvis» supera 0,50, el detector funciona.")
        p.boton("A. Ronda de aciertos: di «Hey Jarvis» 20 veces") { empezar("aciertos") }
        p.texto("Hazlo a varias distancias: 7 veces cerca, 7 a un metro y 6 a tres metros, con pausas de 3 segundos. " +
            "Pronúncialo en inglés («jei yárvis») y NO pulses «Terminar» hasta haberlo dicho las 20 veces. " +
            "Mira el medidor: debería subir al decirlo.")
        p.boton("B. Falsas alarmas: 60 minutos con la TV encendida, sin decirlo") { empezar("tv") }
        p.boton("Terminar y anotar resultado") { terminar() }
        estado = p.texto("", tam = 18f, negrita = true)
        p.texto("Registro de esta prueba:", negrita = true)
        p.texto(Registro.leer(this, id).ifEmpty { "Nada todavía." }, tam = 12f)
    }

    private fun empezar(m: String) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        terminar(anotar = false)
        modo = m; detecciones = 0; maxScore = 0f; inicio = System.currentTimeMillis()
        escucha = Escucha(this,
            alDetectar = { s ->
                detecciones++
                pitido.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
                ui.post { refrescar() }
            },
            alBloque = { s -> actual = s; if (s > maxScore) maxScore = s },
        ).also { it.iniciar() }
        Registro.anotar(this, id, "Inicio modo $m")
        tick()
    }

    private fun tick() {
        if (escucha == null) return
        refrescar()
        if (modo == "tv" && System.currentTimeMillis() - inicio >= 60 * 60_000L) { terminar(); return }
        ui.postDelayed({ tick() }, 1000)
    }

    private fun refrescar() {
        val seg = (System.currentTimeMillis() - inicio) / 1000
        estado.text = when (modo) {
            "aciertos" -> "Detecciones: $detecciones de 20\nTiempo: ${seg}s\n${medidor()}"
            "tv" -> "Falsas alarmas: $detecciones\nTiempo: ${seg / 60} min ${seg % 60} s de 60 min\n${medidor()}"
            else -> ""
        }
    }

    private fun medidor(): String {
        val n = (actual * 20).toInt().coerceIn(0, 20)
        return "Medidor: [" + "█".repeat(n) + "·".repeat(20 - n) + "] ${"%.2f".format(actual)}  (máx ${"%.2f".format(maxScore)})"
    }

    private fun autodiagnostico() {
        terminar(anotar = false)
        estado.text = "Preparando autodiagnóstico…"
        kotlin.concurrent.thread {
            try {
                val res = Autodiagnostico.ejecutar(this) { t -> runOnUiThread { estado.text = t } }
                val txt = res.joinToString("\n") { (f, v, m) -> "«$f» (velocidad $v): ${"%.2f".format(m)}" }
                val ok = res.filter { it.first.contains("Hey") }.any { it.third >= 0.5f }
                Registro.anotar(this, id, "Autodiagnóstico: " + txt.replace("\n", " | ") + " | detector " + if (ok) "OK" else "SIN DETECCIÓN")
                runOnUiThread {
                    estado.text = "Autodiagnóstico:\n$txt\n\n" + if (ok) "El detector funciona. Ahora haz la ronda A con tu voz."
                        else "El detector no reconoce ni la voz del teléfono: probablemente es un fallo de mi código. Envíame los resultados."
                }
            } catch (e: Exception) {
                Registro.anotar(this, id, "Autodiagnóstico ERROR: ${e.message}")
                runOnUiThread { estado.text = "Error en el autodiagnóstico: ${e.message}" }
            }
        }
    }

    private fun terminar(anotar: Boolean = true) {
        val e = escucha ?: return
        e.detener(); escucha = null
        ui.removeCallbacksAndMessages(null)
        if (!anotar) return
        val min = (System.currentTimeMillis() - inicio) / 60000.0
        val txt = when (modo) {
            "aciertos" -> "Resultado aciertos: $detecciones detecciones de 20 intentos (${"%.1f".format(min)} min, puntuación máx ${"%.2f".format(maxScore)})"
            else -> "Resultado TV: $detecciones falsas alarmas en ${"%.1f".format(min)} min"
        }
        Registro.anotar(this, id, txt)
        estado.text = txt
    }

    override fun onDestroy() {
        terminar(anotar = escucha != null)
        pitido.release()
        super.onDestroy()
    }
}
