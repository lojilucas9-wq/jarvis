package com.jarvis.asistente.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import com.jarvis.asistente.ordenes.Interprete
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.util.Registro
import com.jarvis.asistente.voz.Detector
import com.jarvis.asistente.voz.Oido
import com.jarvis.asistente.voz.Recorte
import com.jarvis.asistente.voz.VozDueno
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Registro de la voz del señor para que JARVIS obedezca solo a ella. Se toca «Empezar» una vez y el resto va
 * solo: 6 veces «Jarvis», 2 «Hola, Jarvis» y 4 frases. El audio se usa en memoria y se descarta al terminar.
 */
class RegistrarVozActivity : Activity() {
    private val palabras = List(6) { "Jarvis" } + List(2) { "Hola, Jarvis" }
    private val frases = listOf(
        "Poné una alarma para mañana a las siete y media",
        "Cómo va a estar el clima este fin de semana",
        "Bajá el volumen de la tele y abrí la cámara",
        "Anotá en la lista que tengo que comprar pan y leche",
    )

    @Volatile private var ocupado = false
    @Volatile private var visible = false
    private var pausamos = false
    private var oido: Oido? = null
    private lateinit var pz: Piezas
    private lateinit var consigna: TextView
    private lateinit var estado: TextView
    private lateinit var empezar: TextView
    private lateinit var probar: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pz = Piezas(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.setBackgroundColor(Tema.FONDO)
        val col = pz.columna().apply { setPadding(pz.dp(18), 0, pz.dp(18), pz.dp(24)) }
        col.addView(pz.encabezado("Reconocer mi voz", "Registrar mi voz"))
        col.addView(pz.texto("Busque un lugar sin ruido y sin otras voces. Hable normal, como le habla siempre a JARVIS, y " +
            "aleje un poco el teléfono en algunas. Toque «Empezar» y diga lo que aparece; pasa solo a lo siguiente.", 14f, Tema.TEXTO_2), pz.lp(arriba = 4))
        val t = pz.tarjeta()
        consigna = pz.texto("", 22f, Tema.ORO, titulo = true).apply { gravity = Gravity.CENTER; setPadding(0, pz.dp(22), 0, pz.dp(22)) }
        t.addView(consigna)
        col.addView(t, pz.lp(arriba = 16))
        estado = pz.texto("", 14f, Tema.TEXTO_2).apply { gravity = Gravity.CENTER }
        col.addView(estado, pz.lp(arriba = 12))
        empezar = pz.botonOro("Empezar") { conPermiso { registrar() } }
        col.addView(empezar, pz.lp(arriba = 14))
        probar = pz.botonBorde("Probar: decir «Jarvis»") { conPermiso { probarVoz() } }
        col.addView(probar, pz.lp(arriba = 8))
        col.addView(pz.texto("Privacidad: el audio no se guarda ni se envía. Queda solo una huella numérica de su voz en este teléfono.\n\n" +
            "No es una cerradura: una grabación de su voz podría engañarlo, y con mucho ruido o resfriado puede no reconocerlo.", 13f, Tema.TEXTO_3), pz.lp(arriba = 16))
        val sv = ScrollView(this).apply { addView(col) }
        sv.setOnApplyWindowInsetsListener { v, ins -> val b = ins.getInsets(WindowInsets.Type.systemBars()); v.setPadding(0, b.top, 0, b.bottom); ins }
        setContentView(sv)
        mostrar(if (VozDueno.registrada(this)) "Su voz ya está registrada" else "Listo para empezar", "")
    }

    override fun onStart() {
        super.onStart()
        visible = true
        // El micrófono lo usa la escucha de «Jarvis»: se pausa mientras esta pantalla está abierta.
        if (JarvisService.activo && !JarvisService.microfonoPausado) {
            pausamos = true
            startService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACCION_PAUSAR))
        }
    }

    override fun onStop() {
        visible = false
        oido?.cancelar(); oido = null
        if (pausamos) startService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACCION_REANUDAR))
        pausamos = false
        super.onStop()
    }

    private fun mostrar(titulo: String, detalle: String) = runOnUiThread {
        consigna.text = titulo; estado.text = detalle
        empezar.isEnabled = !ocupado; probar.isEnabled = !ocupado
        empezar.alpha = if (ocupado) 0.4f else 1f
        probar.alpha = if (ocupado || !VozDueno.registrada(this)) 0.4f else 1f
    }

    private fun terminar(titulo: String, detalle: String) { ocupado = false; mostrar(titulo, detalle) }

    private fun conPermiso(hacer: () -> Unit) {
        if (ocupado) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        else { ocupado = true; hacer() }
    }

    private fun registrar() {
        mostrar("Preparando…", "")
        thread(name = "registrar-voz") {
            val tomas = mutableListOf<ShortArray>()
            val largas = mutableListOf<ShortArray>()
            try {
                conMicrofono { mic ->
                    palabras.forEachIndexed { i, p ->
                        mostrar("Diga: «$p»", "${i + 1} de ${palabras.size + frases.size}")
                        tomas += mic.esperarJarvis() ?: return@conMicrofono
                        mostrar("Bien", "")
                        mic.descartar(700)
                    }
                    frases.forEachIndexed { i, f ->
                        mostrar("Diga: «$f»", "${palabras.size + i + 1} de ${palabras.size + frases.size}")
                        largas += mic.esperarFrase() ?: return@conMicrofono
                        mostrar("Bien", "")
                        mic.descartar(500)
                    }
                }
                if (!visible) { terminar("Registro cancelado", "Toque «Empezar» para hacerlo de nuevo."); return@thread }
                if (largas.size < frases.size) {
                    terminar("No lo oí", "Pasaron 20 segundos sin oír lo pedido. Acérquese al teléfono y toque «Empezar»."); return@thread
                }
                mostrar("Un momento…", "Creando la huella de su voz")
                VozDueno.registrar(this, tomas, largas)?.let { terminar("Hay que repetirlo", it); return@thread }
                mostrar("Un momento, en silencio…", "Reviso si este teléfono deja reconocer la voz en cada orden")
                runOnUiThread { probarTubo(largas, 0) }
            } catch (e: Throwable) {
                Registro.anotar(this, "Voz", "ERROR al registrar la voz: ${e.javaClass.simpleName}: ${e.message}")
                terminar("No se pudo", e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Le pasa al reconocedor una frase ya grabada, sin micrófono. Si la entiende, el teléfono acepta audio propio
     * y JARVIS podrá revisar también quién da cada orden.
     */
    private fun probarTubo(largas: List<ShortArray>, i: Int) {
        if (!visible) { VozDueno.setRevisaOrdenes(this, false); finalizar(false); return }
        val o = Oido(this).also { oido = it }
        o.escuchar(grabado = largas[i]) { texto, error, _ ->
            val dichas = Interprete.normalizar(texto ?: "").split(" ").toSet()
            val pedidas = Interprete.normalizar(frases[i]).split(" ").filter { it.length > 3 }
            val ok = pedidas.count { it in dichas } * 2 >= pedidas.size
            Registro.anotar(this, "Voz", "Audio propio en el reconocedor: ${if (ok) "funciona" else "no funciona (${if (texto == null) Oido.describir(error ?: 0) else "entendió otra cosa"})"}")
            if (!ok && i == 0) { probarTubo(largas, 1); return@escuchar }
            VozDueno.setRevisaOrdenes(this, ok)
            finalizar(ok)
        }
    }

    private fun finalizar(revisa: Boolean) {
        VozDueno.activar(this, true)
        terminar("Voz registrada", if (revisa) "JARVIS ya obedece solo a su voz, también en cada orden. Pruébelo abajo, y después con otra persona."
            else "JARVIS ya atiende solo cuando «Jarvis» lo dice usted. Este teléfono no deja revisar la voz de cada orden, " +
                "así que la escucha continua queda en pausa: tendrá que decir «Jarvis» para cada charla.")
    }

    private fun probarVoz() {
        if (!VozDueno.registrada(this)) { terminar("Falta registrar su voz", "Toque «Empezar»."); return }
        mostrar("Diga: «Jarvis»", "Usted u otra persona")
        thread(name = "probar-voz") {
            try {
                var audio: ShortArray? = null
                conMicrofono { audio = it.esperarJarvis() }
                val a = audio ?: run { terminar("No lo oí", "Pruebe de nuevo, más cerca."); return@thread }
                val r = VozDueno.quienLlamo(this, a)
                val num = r.parecido?.let { "Parecido con su voz: ${(it.coerceAtLeast(0f) * 100).toInt()} de 100. De 40 para arriba suele ser usted; menos de 28, otra persona." } ?: "Se oyó muy poca voz."
                Registro.anotar(this, "Voz", "Prueba: ${r.quien} (parecido ${r.parecido?.let { "%.2f".format(it) } ?: "—"})")
                terminar(when (r.quien) {
                    VozDueno.Quien.SI -> "Es usted, señor"
                    VozDueno.Quien.NO -> "Hola, extraño"
                    VozDueno.Quien.DUDA -> "No estoy seguro"
                }, num)
            } catch (e: Throwable) { terminar("No se pudo", e.message ?: e.javaClass.simpleName) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun conMicrofono(hacer: (Mic) -> Unit) {
        Thread.sleep(400) // que la pausa de la escucha libere el micrófono
        val min = AudioRecord.getMinBufferSize(Recorte.FREC, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        Detector(this).use { detector ->
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Recorte.FREC, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, Recorte.FREC))
            try {
                if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Otra app está usando el micrófono.")
                rec.startRecording()
                hacer(Mic(rec, detector))
            } finally { try { rec.stop() } catch (_: Exception) {}; rec.release() }
        }
    }

    /** Lee el micrófono en bloques de 80 ms, igual que la escucha de «Jarvis». */
    private inner class Mic(private val rec: AudioRecord, private val detector: Detector) {
        private val buf = ShortArray(Detector.BLOQUE)
        private val porSegundo = Recorte.FREC / Detector.BLOQUE.toFloat()

        private fun leer(): Boolean {
            var n = 0
            while (n < buf.size) {
                if (!visible) return false
                val r = rec.read(buf, n, buf.size - n)
                if (r <= 0) throw IllegalStateException("Se cortó el micrófono.")
                n += r
            }
            return true
        }

        fun descartar(ms: Int) { repeat(ms / 80) { if (leer()) detector.procesar(buf) } }

        /** Hasta oír «Jarvis» con el mismo recorte que usa la escucha; null si pasan 20 s o se cierra la pantalla. */
        fun esperarJarvis(): ShortArray? {
            val r = Recorte()
            repeat((20 * porSegundo).toInt()) {
                if (!leer()) return null
                r.agregar(buf)
                if (detector.procesar(buf) >= Detector.UMBRAL) {
                    repeat(JarvisService.BLOQUES_COLA) { if (!leer()) return null; r.agregar(buf); detector.procesar(buf) }
                    return r.audio()
                }
            }
            return null
        }

        /** Hasta que se dice algo y se hace silencio (~1 s); null si pasan 20 s o se cierra la pantalla. */
        fun esperarFrase(): ShortArray? {
            val todo = Recorte((20 * porSegundo).toInt())
            var pico = 0; var conVoz = 0; var callado = 0
            repeat((20 * porSegundo).toInt()) {
                if (!leer()) return null
                todo.agregar(buf)
                val p = buf.maxOf { v -> abs(v.toInt()) }
                if (p > pico) pico = p
                if (p > 1000 && p > pico / 8) { conVoz++; callado = 0 } else callado++
                if (conVoz >= 1.2f * porSegundo && callado >= 1.0f * porSegundo) return todo.audio()
            }
            return null
        }
    }
}
