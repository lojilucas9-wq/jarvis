package com.jarvis.pruebas.pruebas

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.TextView
import com.jarvis.pruebas.util.Descargas
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import java.io.File
import kotlin.concurrent.thread

class Prueba4Activity : Activity() {
    private val id = "P4"
    private var sistema: SpeechRecognizer? = null
    private var vosk: SpeechService? = null
    private var voskModelo: Model? = null
    private lateinit var salida: TextView
    private var idioma = "es-ES"
    private val descargando = java.util.concurrent.atomic.AtomicBoolean(false)

    private val urlVosk = "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip"
    private val dirVosk get() = File(filesDir, "vosk")
    private val modeloVosk get() = File(dirVosk, "vosk-model-small-es-0.42")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Pantalla(this, "Prueba 4 · Voz a texto sin Internet")
        p.texto("Qué hace: mira si el reconocedor de voz del sistema entiende español sin conexión. " +
            "Si no, descarga un modelo abierto (Vosk, unos 40 MB) dentro de esta app. " +
            "El audio se procesa en el teléfono y no se guarda.")
        p.texto("Activa el MODO AVIÓN antes de los pasos 3 y 5 (la descarga del paso 4 necesita Internet).",
            negrita = true)

        p.boton("1. ¿El sistema reconoce español offline?") { comprobarSistema() }
        p.boton("2. Pedir al sistema que descargue español (si lo ofrece)") { descargarSistema() }
        p.boton("3. Dictar con el reconocedor del sistema") { dictarSistema() }
        p.boton("4. Descargar modelo Vosk español (~40 MB)") { descargarVosk() }
        p.boton("5. Dictar con Vosk") { dictarVosk() }
        p.boton("Detener dictado") { detener() }

        p.texto("Frases para leer (una por dictado):", negrita = true)
        p.texto(Frases.dictado.mapIndexed { i, f -> "${i + 1}. $f" }.joinToString("\n"))
        salida = p.texto("", tam = 14f)

        p.texto("Al final, valora:", negrita = true)
        listOf(
            "Sistema: entendió casi todo", "Sistema: muchos errores", "Sistema: no funciona sin Internet",
            "Vosk: entendió casi todo", "Vosk: muchos errores",
        ).forEach { r -> p.boton(r) { Registro.anotar(this, id, "Observación: $r"); salida.text = "Anotado: $r" } }
    }

    private fun intentDictado() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, idioma)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }

    private fun mostrar(t: String) = runOnUiThread { salida.text = t }

    private fun permisoMicro(): Boolean {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        return false
    }

    private fun comprobarSistema() {
        val disponible = SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        Registro.anotar(this, id, "Reconocedor en el dispositivo disponible: $disponible")
        if (!disponible) { mostrar("El sistema NO ofrece reconocimiento en el dispositivo."); return }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        r.checkRecognitionSupport(intentDictado(), mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(s: RecognitionSupport) {
                val instalados = s.installedOnDeviceLanguages
                val soportados = s.supportedOnDeviceLanguages
                val espanol = (instalados + soportados).firstOrNull { it.startsWith("es") }
                if (espanol != null) idioma = espanol
                val txt = "Instalados offline: $instalados\nDescargables offline: $soportados\n" +
                    "Pendientes: ${s.pendingOnDeviceLanguages}\nSolo en línea: ${s.onlineLanguages}\n" +
                    "Idioma elegido para la prueba: $idioma"
                Registro.anotar(this@Prueba4Activity, id, txt.replace("\n", " | "))
                mostrar(txt)
                r.destroy()
            }
            override fun onError(error: Int) {
                Registro.anotar(this@Prueba4Activity, id, "checkRecognitionSupport error $error")
                mostrar("El sistema devolvió el error $error al consultar idiomas.")
                r.destroy()
            }
        })
    }

    private fun descargarSistema() {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) { mostrar("No disponible."); return }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        try {
            r.triggerModelDownload(intentDictado())
            Registro.anotar(this, id, "Solicitada descarga del idioma $idioma al sistema")
            mostrar("Solicitado. Si aparece una notificación o diálogo de descarga, acéptalo y vuelve al paso 1.")
        } catch (e: Exception) {
            mostrar("Error: ${e.message}")
        } finally { r.destroy() }
    }

    private fun dictarSistema() {
        if (!permisoMicro()) return
        detener()
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) { mostrar("No disponible."); return }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        sistema = r
        val inicio = System.currentTimeMillis()
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { mostrar("Escuchando… lee una frase.") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { mostrar("Procesando…") }
            override fun onError(error: Int) {
                Registro.anotar(this@Prueba4Activity, id, "Sistema: error $error al dictar")
                mostrar("Error $error (2 = red, 7 = no entendió, 13 = idioma no disponible offline)")
            }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                val ms = System.currentTimeMillis() - inicio
                Registro.anotar(this@Prueba4Activity, id, "Sistema ($idioma, ${ms} ms): «$t»")
                mostrar("Sistema entendió:\n«$t»")
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(intentDictado())
    }

    private fun descargarVosk() {
        if (modeloVosk.exists()) { mostrar("El modelo Vosk ya está descargado."); return }
        if (!descargando.compareAndSet(false, true)) { mostrar("La descarga ya está en marcha, espera."); return }
        thread {
            try {
                dirVosk.mkdirs()
                val zip = File(dirVosk, "modelo.zip")
                Descargas.bajar(urlVosk, zip) { l, t -> mostrar("Descargando Vosk: ${l / 1_000_000} de ${t / 1_000_000} MB") }
                mostrar("Descomprimiendo…")
                Descargas.descomprimir(zip, dirVosk)
                zip.delete()
                Registro.anotar(this, id, "Modelo Vosk descargado")
                mostrar("Modelo Vosk listo. Activa el modo avión y pulsa el paso 5.")
            } catch (e: Exception) {
                Registro.anotar(this, id, "ERROR descargando Vosk: ${e.message}")
                mostrar("Error descargando Vosk: ${e.message}")
            } finally { descargando.set(false) }
        }
    }

    private fun dictarVosk() {
        if (!permisoMicro()) return
        if (!modeloVosk.exists()) { mostrar("Primero descarga el modelo (paso 4)."); return }
        detener()
        thread {
            try {
                val m = voskModelo ?: Model(modeloVosk.absolutePath).also { voskModelo = it }
                val rec = Recognizer(m, 16000f)
                val s = SpeechService(rec, 16000f)
                vosk = s
                val inicio = System.currentTimeMillis()
                s.startListening(object : org.vosk.android.RecognitionListener {
                    override fun onPartialResult(h: String?) {
                        val t = JSONObject(h ?: "{}").optString("partial")
                        if (t.isNotBlank()) mostrar("Vosk (parcial): $t")
                    }
                    override fun onResult(h: String?) {
                        val t = JSONObject(h ?: "{}").optString("text")
                        if (t.isNotBlank()) {
                            val ms = System.currentTimeMillis() - inicio
                            Registro.anotar(this@Prueba4Activity, id, "Vosk (${ms} ms): «$t»")
                            mostrar("Vosk entendió:\n«$t»\n(Sigue escuchando; pulsa Detener al acabar.)")
                        }
                    }
                    override fun onFinalResult(h: String?) {}
                    override fun onError(e: Exception?) { mostrar("Error Vosk: ${e?.message}") }
                    override fun onTimeout() {}
                })
                mostrar("Vosk escuchando… lee las frases.")
            } catch (e: Exception) {
                Registro.anotar(this, id, "ERROR Vosk: ${e.message}")
                mostrar("Error Vosk: ${e.message}")
            }
        }
    }

    private fun detener() {
        sistema?.destroy(); sistema = null
        vosk?.stop(); vosk?.shutdown(); vosk = null
    }

    override fun onDestroy() {
        detener()
        voskModelo?.close()
        super.onDestroy()
    }
}
