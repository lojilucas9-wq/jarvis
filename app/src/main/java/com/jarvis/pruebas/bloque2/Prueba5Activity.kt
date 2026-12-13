package com.jarvis.pruebas.bloque2

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.pruebas.util.Claves
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Prueba 5: escuchar voces candidatas para JARVIS.
 * Nube: Azure (nivel gratuito F0) y Gemini (nivel gratuito, cuota diaria muy baja). Local: Kokoro y Piper (sherpa-onnx).
 * Solo se envían 5 frases fijas, nada personal. Las claves se guardan cifradas (Android Keystore) y nunca se anotan.
 */
class Prueba5Activity : Activity() {
    private val id = "P5"
    private val frases = listOf(
        "Buenas tardes, señor. Tiene dos reuniones hoy.",
        "He puesto una alarma para las siete y media.",
        "El mensaje ya está listo para enviar.",
        "Hoy en Córdoba se esperan veintiocho grados y cielo despejado.",
        "Disculpe, no he entendido la orden. ¿Podría repetirla?",
    )
    private var frase = 0
    private var ultimaVoz: String? = null
    private val ocupado = AtomicBoolean(false)
    private lateinit var estado: TextView
    private lateinit var botonFrase: Button
    private lateinit var claveAzure: EditText
    private lateinit var regionAzure: EditText
    private lateinit var claveGemini: EditText
    private lateinit var estadoClaves: TextView

    private val modelosGemini = listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts", "gemini-2.5-flash-preview-tts")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Pantalla(this, "Prueba 5 · Voces candidatas")
        p.texto("Qué hace: lee frases fijas con varias voces para que elijas la de JARVIS. Las voces de la nube " +
            "necesitan tus claves gratuitas; las locales se descargan una vez y funcionan sin Internet.")
        p.texto("Riesgo: las frases de prueba (nada personal) salen hacia Microsoft o Google al usar sus voces; " +
            "Google puede usarlas para mejorar sus productos. Las claves se guardan cifradas en el teléfono. " +
            "Gemini gratis permite muy pocas peticiones al día (unas 10): cada botón de Gemini gasta una.", negrita = true)

        p.texto("1. Claves (solo hace falta una vez)", tam = 18f, negrita = true)
        claveAzure = campo(p, "Clave de Azure Speech (KEY 1)", secreta = true)
        regionAzure = campo(p, "Región de Azure (ej. eastus, brazilsouth)", secreta = false)
        claveGemini = campo(p, "Clave de Google AI Studio (Gemini)", secreta = true)
        p.boton("Guardar claves (cifradas)") { guardarClaves() }
        p.boton("Borrar claves guardadas") {
            Claves.borrarTodas(this); Registro.anotar(this, id, "Claves borradas"); mostrarClaves()
        }
        estadoClaves = p.texto("", tam = 14f)
        mostrarClaves()

        p.texto("2. Frase", tam = 18f, negrita = true)
        botonFrase = p.boton("") { frase = (frase + 1) % frases.size; textoFrase() }
        textoFrase()
        estado = p.texto("", tam = 16f, negrita = true)

        p.texto("3. Voces en la nube", tam = 18f, negrita = true)
        p.texto("Azure · nivel gratuito: 500.000 caracteres al mes.")
        for ((nombre, voz) in listOf(
            "Ollie (británico multilingüe hablando español)" to "en-GB-OllieMultilingualNeural",
            "Álvaro (España)" to "es-ES-AlvaroNeural",
            "Tomás (Argentina)" to "es-AR-TomasNeural",
            "Jorge (México)" to "es-MX-JorgeNeural")) {
            p.boton("Azure · $nombre") { probar("Azure $voz") { Voces.azure(clave("azure"), clave("azure_region"), voz, frases[frase]) } }
        }
        p.texto("Gemini · gratis con cuota diaria muy baja (cada pulsación gasta una petición).")
        for ((nombre, voz) in listOf("Charon (informativa)" to "Charon", "Algieba (suave)" to "Algieba",
            "Gacrux (madura)" to "Gacrux", "Sadaltager (experta)" to "Sadaltager")) {
            p.boton("Gemini · $nombre") {
                probar("Gemini $voz") {
                    val (a, modelo) = Voces.gemini(clave("gemini"), voz, frases[frase], modelosGemini)
                    Registro.anotar(this, id, "Gemini usó $modelo"); a
                }
            }
        }

        p.texto("4. Voces locales (sin Internet, gratis)", tam = 18f, negrita = true)
        p.texto("Descarga una vez: Kokoro ≈ 130 MB, cada Piper ≈ 65 MB. Mejor con Wi-Fi.")
        val locales = listOf(
            Triple("Kokoro · Alex (masculina)", "kokoro-int8-multi-lang-v1_0", 29),
            Triple("Kokoro · Santa (masculina)", "kokoro-int8-multi-lang-v1_0", 53),
            Triple("Piper · Dave (España, masculina)", "vits-piper-es_ES-davefx-medium", 0),
            Triple("Piper · Ald (México, masculina)", "vits-piper-es_MX-ald-medium", 0))
        for ((nombre, paquete, hablante) in locales) {
            p.boton(nombre) {
                probar("Local $paquete#$hablante") {
                    if (!Voces.instalada(this, paquete)) {
                        Voces.instalar(this, paquete) { t -> runOnUiThread { estado.text = t } }
                        Registro.anotar(this, id, "Descargada voz local $paquete")
                    }
                    runOnUiThread { estado.text = "Generando con $nombre…" }
                    Voces.local(this, paquete, hablante, frases[frase])
                }
            }
        }
        p.boton("Borrar voces locales descargadas") {
            Voces.borrarLocales(this); Registro.anotar(this, id, "Voces locales borradas"); estado.text = "Voces locales borradas."
        }

        p.texto("5. Tu opinión sobre la última voz escuchada", tam = 18f, negrita = true)
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (n in 1..5) fila.addView(Button(this).apply {
            text = "$n"; setOnClickListener {
                val v = ultimaVoz ?: return@setOnClickListener
                Registro.anotar(this@Prueba5Activity, "P5", "Puntuación $n/5 para $v")
                estado.text = "Anotado: $n/5 para $v"
            }
        })
        p.columna.addView(fila)
        p.texto("Registro de esta prueba:", negrita = true)
        p.texto(Registro.leer(this, id).ifEmpty { "Nada todavía." }, tam = 12f)
    }

    private fun campo(p: Pantalla, pista: String, secreta: Boolean) = EditText(this).apply {
        hint = pista
        inputType = if (secreta) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        p.columna.addView(this)
    }

    private fun guardarClaves() {
        var n = 0
        for ((nombre, campo) in listOf("azure" to claveAzure, "azure_region" to regionAzure, "gemini" to claveGemini)) {
            val v = campo.text.toString().trim()
            if (v.isNotEmpty()) { Claves.guardar(this, nombre, v); n++ }
            campo.setText("")
        }
        Registro.anotar(this, id, "Guardadas $n claves (cifradas; su valor no se anota)")
        mostrarClaves()
    }

    private fun mostrarClaves() {
        fun s(n: String) = if (Claves.hay(this, n)) "guardada ✓" else "falta"
        estadoClaves.text = "Azure: clave ${s("azure")}, región ${s("azure_region")} · Gemini: clave ${s("gemini")}"
    }

    private fun clave(n: String) = Claves.leer(this, n) ?: throw ErrorVoz("Falta la clave: escríbela arriba y pulsa Guardar")

    private fun textoFrase() { botonFrase.text = "Frase ${frase + 1}/5 (pulsa para cambiar): «${frases[frase]}»" }

    private fun probar(voz: String, generar: () -> Audio) {
        if (!ocupado.compareAndSet(false, true)) { estado.text = "Espera a que termine la anterior."; return }
        estado.text = "Pidiendo audio a $voz…"
        thread {
            try {
                val t0 = System.currentTimeMillis()
                val a = generar()
                val ms = System.currentTimeMillis() - t0
                val dur = a.muestras.size * 1000L / a.frecuencia
                ultimaVoz = voz
                Registro.anotar(this, id, "$voz · frase ${frase + 1} · tardó ${ms} ms · audio ${dur} ms")
                runOnUiThread { estado.text = "$voz: tardó ${ms} ms. Reproduciendo… Puntúala abajo." }
                Voces.reproducir(a)
            } catch (e: ErrorVoz) {
                val msg = if (e.codigo == 429) "cuota gratuita agotada por hoy (429)" else e.message
                Registro.anotar(this, id, "$voz · ERROR: $msg")
                runOnUiThread { estado.text = "$voz: error: $msg" }
            } catch (e: Throwable) {
                Registro.anotar(this, id, "$voz · ERROR: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
                runOnUiThread { estado.text = "$voz: error: ${e.message}" }
            } finally { ocupado.set(false) }
        }
    }
}
