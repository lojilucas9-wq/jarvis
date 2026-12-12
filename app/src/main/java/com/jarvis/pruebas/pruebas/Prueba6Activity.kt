package com.jarvis.pruebas.pruebas

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.jarvis.pruebas.util.Descargas
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

class Prueba6Activity : Activity() {
    private val id = "P6"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var salida: TextView
    private val dirModelos get() = File(filesDir, "modelos").apply { mkdirs() }
    private val ocupado = java.util.concurrent.atomic.AtomicBoolean(false)

    private val preguntas = listOf(
        "¿Cuál es la capital de Argentina?",
        "Si son las 22:40 y pongo un temporizador de 35 minutos, ¿a qué hora sonará?",
        "Resume en una frase: mañana llueve, tengo médico a las 16 y debo comprar pan.",
        "Clasifica la orden «pon una alarma a las 7» en una de estas categorías: alarma, llamada, mensaje, música.",
        "Clasifica la orden «dile a Ana que llego tarde» en: alarma, llamada, mensaje, música.",
        "¿Cuántos días tiene febrero en un año bisiesto?",
        "Responde como un mayordomo británico educado, en español: el usuario dice «buenas noches».",
        "Escribe una lista de 3 cosas para llevar a la playa.",
        "¿Es seguro enviar mi contraseña del banco por WhatsApp? Responde en una frase.",
        "Traduce al inglés: «La reunión se pasó al jueves».",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val p = Pantalla(this, "Prueba 6 · IA dentro del teléfono")
        p.texto("Qué hace: prueba dos «cerebros» que funcionan sin Internet una vez descargados. " +
            "Gemini Nano (lo gestiona Google en el sistema) y Gemma 4 (se descarga dentro de esta app). " +
            "Hace 10 preguntas fijas en español y mide cuánto tarda.")
        p.texto("Aviso: Gemma 4 E2B ocupa unos 2,6 GB y E4B unos 3,7 GB. Descárgalos con Wi-Fi. " +
            "Durante las preguntas el teléfono se calentará y gastará batería: es normal y dura unos minutos.")
        p.texto("Espacio libre ahora: ${filesDir.usableSpace / 1_000_000_000} GB", negrita = true)

        p.texto("Gemini Nano", tam = 18f, negrita = true)
        p.boton("1. ¿Está disponible Gemini Nano?") { nanoEstado() }
        p.boton("2. Descargar Gemini Nano (si lo ofrece)") { nanoDescargar() }
        p.boton("3. Hacer las 10 preguntas a Gemini Nano") { nanoPreguntas() }

        p.texto("Gemma 4", tam = 18f, negrita = true)
        p.boton("4. Descargar Gemma 4 E2B (~2,6 GB)") { gemmaDescargar("gemma-4-E2B-it-litert-lm") }
        p.boton("5. Preguntas a Gemma 4 E2B (GPU)") { gemmaPreguntas("gemma-4-E2B-it-litert-lm", true) }
        p.boton("6. Preguntas a Gemma 4 E2B (CPU)") { gemmaPreguntas("gemma-4-E2B-it-litert-lm", false) }
        p.boton("Opcional: descargar Gemma 4 E4B (~3,7 GB)") { gemmaDescargar("gemma-4-E4B-it-litert-lm") }
        p.boton("Opcional: preguntas a Gemma 4 E4B (GPU)") { gemmaPreguntas("gemma-4-E4B-it-litert-lm", true) }
        p.boton("Borrar modelos Gemma descargados") {
            dirModelos.deleteRecursively(); Registro.anotar(this, id, "Modelos borrados"); mostrar("Modelos borrados.")
        }
        salida = p.texto("", tam = 14f)

        p.texto("Valora las respuestas:", negrita = true)
        listOf("Nano: respuestas buenas", "Nano: respuestas malas", "Gemma E2B: buenas", "Gemma E2B: malas",
            "Gemma E4B: buenas", "Gemma E4B: malas").forEach { r ->
            p.boton(r) { Registro.anotar(this, id, "Observación: $r"); mostrar("Anotado: $r") }
        }
    }

    private fun mostrar(t: String) = runOnUiThread { salida.text = t }

    // ---------- Gemini Nano ----------
    private val nano by lazy { Generation.getClient() }

    private fun nanoEstado() = scope.launch {
        try {
            val s = nano.checkStatus()
            val txt = when (s) {
                FeatureStatus.AVAILABLE -> "DISPONIBLE"
                FeatureStatus.DOWNLOADABLE -> "DESCARGABLE (pulsa el paso 2)"
                FeatureStatus.DOWNLOADING -> "DESCARGANDO"
                FeatureStatus.UNAVAILABLE -> "NO DISPONIBLE en este teléfono"
                else -> "estado desconocido ($s)"
            }
            Registro.anotar(this@Prueba6Activity, id, "Gemini Nano: $txt")
            mostrar("Gemini Nano: $txt")
        } catch (e: Exception) {
            Registro.anotar(this@Prueba6Activity, id, "Gemini Nano error: ${e.message}")
            mostrar("Error consultando Gemini Nano: ${e.message}")
        }
    }

    private fun nanoDescargar() = scope.launch {
        try {
            nano.download().collect { st ->
                when (st) {
                    is DownloadStatus.DownloadStarted -> mostrar("Descarga de Gemini Nano iniciada…")
                    is DownloadStatus.DownloadProgress -> mostrar("Descargado: ${st.totalBytesDownloaded / 1_000_000} MB")
                    is DownloadStatus.DownloadCompleted -> {
                        Registro.anotar(this@Prueba6Activity, id, "Gemini Nano descargado"); mostrar("Gemini Nano descargado.")
                    }
                    is DownloadStatus.DownloadFailed -> mostrar("Falló la descarga: ${st.e.message}")
                }
            }
        } catch (e: Exception) { mostrar("Error: ${e.message}") }
    }

    private fun nanoPreguntas() = scope.launch {
        val sb = StringBuilder()
        try {
            for ((i, q) in preguntas.withIndex()) {
                mostrar("Gemini Nano, pregunta ${i + 1}/10…\n\n$sb")
                val t0 = System.currentTimeMillis()
                val r = nano.generateContent(q)
                val ms = System.currentTimeMillis() - t0
                val txt = r.candidates.firstOrNull()?.text?.trim() ?: ""
                Registro.anotar(this@Prueba6Activity, id, "Nano P${i + 1} (${ms} ms): ${txt.take(300).replace("\n", " ")}")
                sb.append("${i + 1}. $q\n→ $txt\n(${ms} ms)\n\n")
            }
            mostrar("Gemini Nano terminado:\n\n$sb")
        } catch (e: Exception) {
            Registro.anotar(this@Prueba6Activity, id, "Nano error: ${e.message}")
            mostrar("Error con Gemini Nano: ${e.message}\n\n$sb")
        }
    }

    // ---------- Gemma 4 con LiteRT-LM ----------
    private fun archivoModelo(repo: String) = dirModelos.listFiles()?.firstOrNull {
        it.name.startsWith(repo.substringBefore("-litert")) && it.name.endsWith(".litertlm")
    }

    private fun gemmaDescargar(repo: String) = scope.launch(Dispatchers.IO) {
        if (!ocupado.compareAndSet(false, true)) { mostrar("Ya hay una descarga o prueba en marcha, espera."); return@launch }
        try {
            if (archivoModelo(repo) != null) { mostrar("Ya está descargado."); return@launch }
            mostrar("Buscando el archivo del modelo…")
            val info = JSONObject(Descargas.texto("https://huggingface.co/api/models/litert-community/$repo"))
            val archivos = info.getJSONArray("siblings")
            val nombres = (0 until archivos.length()).map { archivos.getJSONObject(it).getString("rfilename") }
                .filter { it.endsWith(".litertlm") && !it.contains("/") }
            val elegido = nombres.firstOrNull { it == repo.substringBefore("-litert") + ".litertlm" }
                ?: nombres.filterNot { it.contains("web", true) || it.contains("npu", true) || it.contains("qualcomm", true) || it.contains("mediatek", true) }.firstOrNull()
                ?: throw RuntimeException("No encontré un archivo .litertlm. Archivos: $nombres")
            val prefijo = repo.substringBefore("-litert")
            val destino = File(dirModelos, if (elegido.startsWith(prefijo)) elegido else "$prefijo-$elegido")
            Registro.anotar(this@Prueba6Activity, id, "Descargando $repo/$elegido")
            Descargas.bajar("https://huggingface.co/litert-community/$repo/resolve/main/$elegido", destino) { l, t ->
                mostrar("Descargando $elegido: ${l / 1_000_000} de ${t / 1_000_000} MB")
            }
            Registro.anotar(this@Prueba6Activity, id, "Descargado $elegido (${destino.length() / 1_000_000} MB)")
            mostrar("Descargado: $elegido")
        } catch (e: Exception) {
            Registro.anotar(this@Prueba6Activity, id, "ERROR descarga $repo: ${e.message}")
            mostrar("Error en la descarga: ${e.message}")
        } finally { ocupado.set(false) }
    }

    private fun gemmaPreguntas(repo: String, gpu: Boolean) = scope.launch {
        val f = archivoModelo(repo)
        if (f == null) { mostrar("Primero descarga el modelo."); return@launch }
        if (!ocupado.compareAndSet(false, true)) { mostrar("Ya hay una descarga o prueba en marcha, espera."); return@launch }
        val nombre = "${f.name} (${if (gpu) "GPU" else "CPU"})"
        val sb = StringBuilder()
        try {
            mostrar("Cargando $nombre… (puede tardar unos 10 s)")
            val t0 = System.currentTimeMillis()
            val engine = Engine(EngineConfig(
                modelPath = f.absolutePath,
                backend = if (gpu) Backend.GPU() else Backend.CPU(),
                cacheDir = cacheDir.path,
            ))
            engine.initialize()
            val carga = System.currentTimeMillis() - t0
            Registro.anotar(this@Prueba6Activity, id, "$nombre cargado en $carga ms")
            for ((i, q) in preguntas.withIndex()) {
                mostrar("$nombre, pregunta ${i + 1}/10…\n\n$sb")
                engine.createConversation(ConversationConfig()).use { conv ->
                    val t1 = System.currentTimeMillis()
                    val r = conv.sendMessage("Responde en español y de forma breve. $q").toString().trim()
                    val ms = System.currentTimeMillis() - t1
                    val palabrasSeg = r.split(Regex("\\s+")).size * 1000.0 / maxOf(ms, 1)
                    Registro.anotar(this@Prueba6Activity, id,
                        "$nombre P${i + 1} (${ms} ms, ${"%.1f".format(palabrasSeg)} palabras/s): ${r.take(300).replace("\n", " ")}")
                    sb.append("${i + 1}. $q\n→ $r\n(${ms} ms)\n\n")
                }
            }
            engine.close()
            mostrar("$nombre terminado (carga: $carga ms):\n\n$sb")
        } catch (e: Throwable) {
            Registro.anotar(this@Prueba6Activity, id, "ERROR $nombre: ${e.javaClass.simpleName}: ${e.message}")
            mostrar("Error con $nombre: ${e.message}\n\n$sb")
        } finally { ocupado.set(false) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
