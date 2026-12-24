package com.jarvis.asistente.pantalla

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.util.Registro

/** JARVIS como asistente del teléfono. Android lo mantiene vivo mientras el señor lo tenga elegido. */
class JarvisVoiceService : VoiceInteractionService() {
    override fun onReady() { super.onReady(); actual = this; Registro.anotar(this, "Asistente", "Android activó a JARVIS como asistente del teléfono") }
    override fun onShutdown() { actual = null; super.onShutdown() }
    override fun onDestroy() { actual = null; super.onDestroy() }

    fun leerPantalla() = Handler(Looper.getMainLooper()).post {
        showSession(Bundle().apply { putBoolean(LEER, true) }, VoiceInteractionSession.SHOW_WITH_ASSIST)
    }

    /** Gestos: pide el contenido de la app en pantalla para «agarrarlo» con la mano. */
    fun agarrar() = Handler(Looper.getMainLooper()).post {
        showSession(Bundle().apply { putBoolean(AGARRAR, true) }, VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
    }

    companion object {
        const val LEER = "jarvis_leer"
        const val AGARRAR = "jarvis_agarrar"
        @Volatile var actual: JarvisVoiceService? = null; private set
    }
}

class JarvisSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = JarvisSession(this)
}

/** Sesión sin ventana: lee la pantalla si se la pidieron por voz; con el botón, JARVIS se pone a escuchar. */
class JarvisSession(private val ctx: Context) : VoiceInteractionSession(ctx) {
    private var leyendo = false
    private var agarrando = false
    private var preparando = false
    private val reloj = Handler(Looper.getMainLooper())

    override fun onPrepareShow(args: Bundle?, showFlags: Int) { super.onPrepareShow(args, showFlags); setUiEnabled(false) }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        agarrando = args?.getBoolean(JarvisVoiceService.AGARRAR) == true
        if (agarrando) {
            Registro.anotar(ctx, "Gestos", "Sesión del asistente abierta (pedidos: ${if (showFlags and SHOW_WITH_ASSIST != 0) "contenido " else ""}${if (showFlags and SHOW_WITH_SCREENSHOT != 0) "imagen" else ""})")
            // Si la app no comparte nada en 2,5 s, el gesto sigue con la captura de pantalla.
            reloj.postDelayed({ if (agarrando) { agarrando = false; com.jarvis.asistente.gestos.Agarre.entregar(ctx, null); hide() } }, 2_500)
            return
        }
        leyendo = args?.getBoolean(JarvisVoiceService.LEER) == true
        // Con los gestos listos, mantener Inicio prepara lo que hay en pantalla para llevarlo con la mano.
        if (!leyendo && com.jarvis.asistente.gestos.GestosService.activo) {
            preparando = true
            reloj.postDelayed({ if (preparando) { preparando = false; hide() } }, 2_500)
            return
        }
        if (!leyendo) { JarvisService.atenderAhora(ctx); hide(); return }
        // Si Android no manda nada, la sesión no queda abierta.
        reloj.postDelayed({ if (leyendo) { leyendo = false; hide() } }, 6_000)
    }

    override fun onHandleScreenshot(screenshot: android.graphics.Bitmap?) {
        if (preparando) { com.jarvis.asistente.gestos.Agarre.prepararImagen(screenshot); return }
        if (com.jarvis.asistente.gestos.Agarre.alCapturar == null) return
        Registro.anotar(ctx, "Gestos", "Imagen de la pantalla: ${if (screenshot == null) "Android no la dio" else "${screenshot.width}x${screenshot.height}"}")
        com.jarvis.asistente.gestos.Agarre.captura(screenshot)
        if (!agarrando) hide()
    }

    override fun onHandleAssist(state: AssistState) {
        if (preparando) {
            if (!state.isFocused) return
            preparando = false
            reloj.removeCallbacksAndMessages(null)
            com.jarvis.asistente.gestos.Agarre.preparar(ctx, state)
            android.widget.Toast.makeText(ctx, "Listo, señor: cierre el puño para llevarlo", android.widget.Toast.LENGTH_SHORT).show()
            // La imagen puede llegar un instante después.
            reloj.postDelayed({ hide() }, 1_200)
            return
        }
        if (agarrando) {
            if (!state.isFocused) return
            agarrando = false
            reloj.removeCallbacksAndMessages(null)
            com.jarvis.asistente.gestos.Agarre.entregar(ctx, state)
            // La imagen de la pantalla puede llegar un poco después: se espera hasta 1,5 s antes de cerrar.
            if (com.jarvis.asistente.gestos.Agarre.alCapturar == null) hide() else reloj.postDelayed({ hide() }, 1_500)
            return
        }
        if (!leyendo) return
        // Con pantalla dividida llega una por app: se usa la que tiene el foco.
        if (!state.isFocused) return
        leyendo = false
        reloj.removeCallbacksAndMessages(null)
        Pantalla.entregar(try { Pantalla.textoDe(state.assistStructure) } catch (e: Exception) {
            Registro.anotar(ctx, "Pantalla", "ERROR al leer: ${e.javaClass.simpleName}"); "" })
        hide()
    }
}

/**
 * Android exige que un asistente traiga su propio reconocedor de voz y pasa a ser el de las demás apps.
 * Este solo le pasa el pedido al reconocedor sin conexión del teléfono, para que el dictado de otras apps siga andando.
 */
class JarvisRecognitionService : RecognitionService() {
    private var rec: SpeechRecognizer? = null

    override fun onStartListening(intent: Intent, cb: Callback) {
        rec?.destroy(); rec = null
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) { try { cb.error(SpeechRecognizer.ERROR_CLIENT) } catch (_: Exception) {}; return }
        fun intentar(f: () -> Unit) = try { f() } catch (_: android.os.RemoteException) {}
        rec = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) = intentar { cb.readyForSpeech(p) }
                override fun onBeginningOfSpeech() = intentar { cb.beginningOfSpeech() }
                override fun onRmsChanged(r: Float) = intentar { cb.rmsChanged(r) }
                override fun onBufferReceived(b: ByteArray?) = intentar { cb.bufferReceived(b) }
                override fun onEndOfSpeech() = intentar { cb.endOfSpeech() }
                override fun onError(e: Int) { intentar { cb.error(e) }; soltar() }
                override fun onResults(r: Bundle?) { intentar { cb.results(r) }; soltar() }
                override fun onPartialResults(r: Bundle?) = intentar { cb.partialResults(r) }
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            startListening(Intent(intent).setComponent(null).setPackage(null))
        }
    }

    private fun soltar() { rec?.destroy(); rec = null }
    override fun onStopListening(cb: Callback) { rec?.stopListening() }
    override fun onCancel(cb: Callback) { rec?.cancel(); soltar() }
    override fun onDestroy() { soltar(); super.onDestroy() }
}
