package com.jarvis.pruebas.pruebas

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaRecorder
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
    @Volatile private var nivelMax = 0
    // Picos por intento: cada vez que la puntuación sube de 0,05 y vuelve a bajar se guarda su máximo.
    private val picos = java.util.Collections.synchronizedList(mutableListOf<Float>())
    private var epMax = 0f
    private var epBajos = 0
    private var micNormal = false
    private var propio = false
    private lateinit var botonModelo: android.widget.Button
    private lateinit var botonFuente: android.widget.Button
    private lateinit var estado: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val pitido = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val p = Pantalla(this, "Prueba 3 · Precisión de la palabra clave")
        p.texto("Qué hace: escucha con el micrófono y cuenta cuántas veces detecta la palabra clave. " +
            "Todo se procesa en el teléfono; el audio no se guarda.")
        propio = DetectorPalabra.hayPropio(this)
        p.texto(if (propio) "Esta versión trae un detector propio, entrenado para «Jarvis» a secas con acento en español. " +
            "Di solo «Jarvis», como lo dirías normalmente. Con el botón de abajo puedes volver al modelo en inglés «Hey Jarvis»."
            else "Esta versión solo trae el modelo en inglés «Hey Jarvis».", negrita = true)
        botonModelo = p.boton("") { cambiarModelo() }
        botonModelo.isEnabled = DetectorPalabra.hayPropio(this)
        textoModelo()

        p.boton("0. Autodiagnóstico (el teléfono dice «Hey Jarvis» sin usar el micrófono)") { autodiagnostico() }
        p.texto("Empieza por aquí. Tarda unos 20 segundos. Si alguna puntuación de «Hey Jarvis» supera 0,50, el detector funciona.")
        p.boton("A. Ronda de aciertos: di la palabra 20 veces") { empezar("aciertos") }
        p.texto("Di la palabra («Jarvis» o «Hey Jarvis», según el modelo) 10 veces a medio metro y 10 veces a unos dos metros, con voz normal. " +
            "Entre una y otra espera a que el medidor vuelva a cero (unos 4 segundos). " +
            "Al terminar pulsa «Terminar y anotar resultado». Ahora se anota la puntuación de cada intento, " +
            "así sabremos qué umbral te sirve sin repetir la prueba.")
        botonFuente = p.boton("Micrófono: modo reconocimiento de voz (pulsa para cambiar)") { cambiarFuente() }
        p.texto("Si te sobra tiempo: haz una segunda ronda A con el otro modo de micrófono, para comparar.")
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
        terminar()
        modo = m; detecciones = 0; maxScore = 0f; nivelMax = 0; inicio = System.currentTimeMillis()
        picos.clear(); epMax = 0f; epBajos = 0
        escucha = Escucha(this,
            alDetectar = { s ->
                detecciones++
                pitido.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
                ui.post { refrescar() }
            },
            alBloque = { s, nivel -> bloque(s, nivel) },
            modelo = modeloActual(),
            umbral = if (propio) 0.4f else 0.5f,
            fuente = if (micNormal) MediaRecorder.AudioSource.MIC else MediaRecorder.AudioSource.VOICE_RECOGNITION,
        ).also { it.iniciar() }
        Registro.anotar(this, id, "Inicio modo $m (${nombreFuente()}, ${nombreModelo()})")
        tick()
    }

    private fun modeloActual() = if (propio) DetectorPalabra.MODELO_PROPIO else DetectorPalabra.MODELO_HEY
    private fun nombreModelo() = if (propio) "modelo propio «Jarvis»" else "modelo «Hey Jarvis»"

    private fun textoModelo() {
        botonModelo.text = "Modelo: " + nombreModelo() + if (DetectorPalabra.hayPropio(this)) " (pulsa para cambiar)" else ""
    }

    private fun cambiarModelo() {
        terminar()
        propio = !propio
        textoModelo()
    }

    private fun nombreFuente() = if (micNormal) "micrófono normal" else "micrófono de reconocimiento de voz"

    private fun cambiarFuente() {
        terminar()
        micNormal = !micNormal
        botonFuente.text = "Micrófono: modo " + (if (micNormal) "normal" else "reconocimiento de voz") + " (pulsa para cambiar)"
    }

    // Se llama desde el hilo de audio, una vez cada 80 ms.
    private fun bloque(s: Float, nivel: Int) {
        actual = s
        if (s > maxScore) maxScore = s
        if (nivel > nivelMax) nivelMax = nivel
        if (s >= 0.05f) {
            if (s > epMax) epMax = s
            epBajos = 0
        } else if (epMax > 0f && ++epBajos >= 10) {
            picos.add(epMax); epMax = 0f; epBajos = 0
        }
    }

    private fun resumenPicos(): String {
        if (epMax > 0f) { picos.add(epMax); epMax = 0f }
        val l = synchronized(picos) { picos.sortedDescending() }
        val umbrales = listOf(0.5f, 0.4f, 0.3f, 0.2f, 0.1f)
        val cuenta = umbrales.joinToString(", ") { u -> "≥${"%.1f".format(u)}: ${l.count { it >= u }}" }
        val lista = if (l.isEmpty()) "ninguno" else l.joinToString(" ") { "%.2f".format(it) }
        return "picos (${l.size}): $lista | por umbral: $cuenta"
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
                val res = Autodiagnostico.ejecutar(this, modeloActual()) { t -> runOnUiThread { estado.text = t } }
                val txt = res.joinToString("\n") { (f, v, m) -> "«$f» (velocidad $v): ${"%.2f".format(m)}" }
                val ok = res.filter { it.first.contains("Jarvis") }.any { it.third >= 0.5f }
                Registro.anotar(this, id, "Autodiagnóstico (${nombreModelo()}): " + txt.replace("\n", " | ") + " | detector " + if (ok) "OK" else "SIN DETECCIÓN")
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
        val db = if (nivelMax > 0) "%.0f".format(20 * kotlin.math.log10(nivelMax / 32768.0)) else "-inf"
        val txt = when (modo) {
            "aciertos" -> "Resultado aciertos (${nombreFuente()}, ${nombreModelo()}): $detecciones detecciones de 20 intentos (${"%.1f".format(min)} min, puntuación máx ${"%.2f".format(maxScore)}, volumen máx $db dBFS) | " + resumenPicos()
            else -> "Resultado TV (${nombreFuente()}, ${nombreModelo()}): $detecciones falsas alarmas en ${"%.1f".format(min)} min | " + resumenPicos()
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
