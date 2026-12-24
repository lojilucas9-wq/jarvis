package com.jarvis.asistente.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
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
import com.jarvis.asistente.voz.CortaVoz
import com.jarvis.asistente.voz.Detector
import com.jarvis.asistente.voz.Oido
import com.jarvis.asistente.voz.Recorte
import com.jarvis.asistente.voz.VozDueno
import kotlin.concurrent.thread
import kotlin.math.log10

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
    private lateinit var medidor: TextView
    /** Por qué no se pudo tomar la voz, para decírselo. */
    @Volatile private var problema = ""
    private lateinit var empezar: TextView
    private lateinit var probar: TextView
    private lateinit var revisar: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pz = Piezas(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.setBackgroundColor(Tema.FONDO)
        val col = pz.columna().apply { setPadding(pz.dp(18), 0, pz.dp(18), pz.dp(24)) }
        col.addView(pz.encabezado("Reconocer mi voz", "Registrar mi voz"))
        col.addView(pz.texto("Busque un lugar sin ruido y sin otras voces. Hable normal, como le habla siempre a JARVIS, y " +
            "aleje un poco el teléfono en algunas. Toque «Empezar», diga lo que aparece y haga una pausa: pasa solo a lo siguiente. " +
            "Las barras muestran cuánto lo oye el micrófono.", 14f, Tema.TEXTO_2), pz.lp(arriba = 4))
        val t = pz.tarjeta()
        consigna = pz.texto("", 22f, Tema.ORO, titulo = true).apply { gravity = Gravity.CENTER; setPadding(0, pz.dp(22), 0, pz.dp(22)) }
        t.addView(consigna)
        medidor = pz.mono("▯".repeat(12), 18f).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, pz.dp(10)); contentDescription = "Volumen que oye el micrófono" }
        t.addView(medidor)
        col.addView(t, pz.lp(arriba = 16))
        estado = pz.texto("", 14f, Tema.TEXTO_2).apply { gravity = Gravity.CENTER }
        col.addView(estado, pz.lp(arriba = 12))
        empezar = pz.botonOro("Empezar") { conPermiso { registrar() } }
        col.addView(empezar, pz.lp(arriba = 14))
        probar = pz.botonBorde("Probar: decir «Jarvis»") { conPermiso { probarVoz() } }
        col.addView(probar, pz.lp(arriba = 8))
        revisar = pz.botonBorde("Revisar solo las órdenes (3 frases)") { conPermiso { revisarOrdenes() } }
        col.addView(revisar, pz.lp(arriba = 8))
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
        revisar.isEnabled = !ocupado; revisar.alpha = probar.alpha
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
            var detectadas = 0
            problema = ""
            try {
                conMicrofono { mic ->
                    palabras.forEachIndexed { i, p ->
                        mostrar("Diga: «$p»", "${i + 1} de ${palabras.size + frases.size}")
                        tomas += mic.esperarPalabra() ?: return@conMicrofono
                        if (mic.puntaje >= Detector.UMBRAL) detectadas++
                        Registro.anotar(this, "Voz", "Registro ${i + 1}: puntaje de «Jarvis» ${"%.2f".format(mic.puntaje)}")
                        mostrar("Bien", "")
                        mic.descartar(400)
                    }
                    frases.forEachIndexed { i, f ->
                        mostrar("Diga: «$f»", "${palabras.size + i + 1} de ${palabras.size + frases.size}")
                        largas += mic.esperarFrase() ?: return@conMicrofono
                        mostrar("Bien", "")
                        mic.descartar(400)
                    }
                }
                if (!visible) { terminar("Registro cancelado", "Toque «Empezar» para hacerlo de nuevo."); return@thread }
                if (largas.size < frases.size) {
                    terminar("No lo oí", "$problema Después toque «Empezar»."); return@thread
                }
                mostrar("Un momento…", "Creando la huella de su voz")
                VozDueno.registrar(this, tomas, largas)?.let { terminar("Hay que repetirlo", it); return@thread }
                mostrar("Un momento, en silencio…", "Reviso si este teléfono deja reconocer la voz en cada orden")
                runOnUiThread { probarTubo(listOf(3, 1, 2, 0).map { frases[it] to largas[it] }, 0, detectadas) }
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
    private fun probarTubo(largas: List<Pair<String, ShortArray>>, i: Int, detectadas: Int) {
        if (!visible) { VozDueno.setRevisaOrdenes(this, false); finalizar(false, detectadas); return }
        val (pedida, audio) = largas[i]
        val o = Oido(this).also { oido = it }
        o.escuchar(grabado = audio) { texto, error, _ ->
            val dichas = Interprete.normalizar(texto ?: "").split(" ").toSet()
            val pedidas = Interprete.normalizar(pedida).split(" ").filter { it.length > 3 }.toSet()
            // Se tocó todo en silencio: con dos palabras de la frase ya es claro que oyó la grabación. No se pide más
            // porque el reconocedor escribe a su manera («pon», «7:30»).
            val iguales = pedidas.count { it in dichas }
            val ok = iguales >= 2
            Registro.anotar(this, "Voz", "Audio propio en el reconocedor, prueba ${i + 1}: " +
                if (texto == null) "sin texto (${Oido.describir(error ?: 0)})" else "$iguales de ${pedidas.size} palabras → ${if (ok) "funciona" else "no alcanza"}")
            if (!ok && i + 1 < largas.size) {
                // El reconocedor da error 11 si se reabre al instante.
                consigna.postDelayed({ probarTubo(largas, i + 1, detectadas) }, 1500)
                return@escuchar
            }
            VozDueno.setRevisaOrdenes(this, ok)
            finalizar(ok, detectadas)
        }
    }

    /** Repite solo la prueba de las órdenes, sin registrar la voz de nuevo. */
    private fun revisarOrdenes() {
        if (!VozDueno.registrada(this)) { terminar("Falta registrar su voz", "Toque «Empezar»."); return }
        mostrar("Preparando…", "")
        thread(name = "revisar-ordenes") {
            try {
                val largas = mutableListOf<Pair<String, ShortArray>>()
                val pedidas = listOf(frases[3], frases[1], frases[2])
                problema = ""
                conMicrofono { mic ->
                    pedidas.forEachIndexed { i, f ->
                        mostrar("Diga: «$f»", "${i + 1} de ${pedidas.size}")
                        largas += f to (mic.esperarFrase() ?: return@conMicrofono)
                        mostrar("Bien", "")
                        mic.descartar(400)
                    }
                }
                if (largas.size < pedidas.size) { terminar("No lo oí", problema.ifEmpty { "Se canceló." }); return@thread }
                mostrar("Un momento, en silencio…", "Reviso si este teléfono deja reconocer la voz en cada orden")
                runOnUiThread { probarTubo(largas, 0, palabras.size) }
            } catch (e: Throwable) { terminar("No se pudo", e.message ?: e.javaClass.simpleName) }
        }
    }

    private fun finalizar(revisa: Boolean, detectadas: Int) {
        VozDueno.activar(this, true)
        terminar("Voz registrada", (if (revisa) "JARVIS ya obedece solo a su voz, también en cada orden. Pruébelo abajo, y después con otra persona."
            else "JARVIS ya atiende solo cuando «Jarvis» lo dice usted. Este teléfono no deja revisar la voz de cada orden, " +
                "así que la escucha continua queda en pausa: tendrá que decir «Jarvis» para cada charla.") +
            if (detectadas < 6) "\n\nOjo: el detector que despierta a JARVIS lo oyó $detectadas de ${palabras.size} veces. Avíseme ese número, porque eso se arregla aparte." else "")
    }

    private fun probarVoz() {
        if (!VozDueno.registrada(this)) { terminar("Falta registrar su voz", "Toque «Empezar»."); return }
        mostrar("Diga: «Jarvis»", "Usted u otra persona")
        thread(name = "probar-voz") {
            try {
                var audio: ShortArray? = null
                var oyo = false
                conMicrofono { problema = ""; audio = it.esperarPalabra(); oyo = it.puntaje >= Detector.UMBRAL }
                val a = audio ?: run { terminar("No lo oí", problema); return@thread }
                val r = VozDueno.quienLlamo(this, a)
                val num = r.parecido?.let { "Parecido con su voz: ${(it.coerceAtLeast(0f) * 100).toInt()} de 100. De 40 para arriba suele ser usted; menos de 28, otra persona." } ?: "Se oyó muy poca voz."
                Registro.anotar(this, "Voz", "Prueba: ${r.quien} (parecido ${r.parecido?.let { "%.2f".format(it) } ?: "—"})")
                terminar(when (r.quien) {
                    VozDueno.Quien.SI -> "Es usted, señor"
                    VozDueno.Quien.NO -> "Hola, extraño"
                    VozDueno.Quien.DUDA -> "No estoy seguro"
                }, num + if (oyo) "" else "\nPero el detector que despierta a JARVIS no lo tomó como «Jarvis».")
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
                // El mismo micrófono que usa la escucha: con un auricular conectado, Android a veces da el del auricular, mudo.
                getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { rec.setPreferredDevice(it) }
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

        private val corte = CortaVoz()
        private var maximo = 0f
        private var silenciado = false
        /** Mayor puntaje del detector de «Jarvis» en la última palabra. */
        var puntaje = 0f; private set

        fun descartar(ms: Int) { repeat(ms / 80) { if (leer()) detector.procesar(buf) }; corte.reiniciar() }

        /** Una palabra o frase corta. No depende del detector: acá ya se sabe qué se pidió decir. */
        fun esperarPalabra(): ShortArray? = esperar(minVoz = 3, maxVoz = 25, silencio = 6)

        fun esperarFrase(): ShortArray? = esperar(minVoz = 10, maxVoz = 150, silencio = 12)

        /** Hasta que se dice algo y se hace silencio; null si pasan 20 s o se cierra la pantalla. */
        private fun esperar(minVoz: Int, maxVoz: Int, silencio: Int): ShortArray? {
            corte.reiniciar()
            puntaje = 0f; maximo = 0f; silenciado = false
            repeat((20 * porSegundo).toInt()) {
                if (!leer()) return null
                puntaje = maxOf(puntaje, detector.procesar(buf))
                val a = corte.agregar(buf, minVoz, maxVoz, silencio)
                maximo = maxOf(maximo, corte.nivel)
                if (it % 12 == 0 && rec.activeRecordingConfiguration?.isClientSilenced == true) silenciado = true
                mostrarNivel(corte.nivel)
                if (a != null) {
                    if (VozDueno.alcanza(a)) return a
                    runOnUiThread { estado.text = "Muy corta. Dígala de nuevo, con calma." }
                }
            }
            problema = when {
                silenciado -> "Android le está dando el micrófono a otra app. Cierre las que puedan usarlo (grabadora, llamadas) y repita."
                maximo < 20f -> "El micrófono no recibe sonido. Revise que el acceso al micrófono no esté bloqueado en los ajustes rápidos."
                else -> "Pasaron 20 segundos sin que pudiera separar su voz del silencio. Acérquese un poco y haga una pausa después de cada frase."
            }
            Registro.anotar(this@RegistrarVozActivity, "Voz", "Registro: no se tomó la voz (volumen máximo ${db(maximo)} dBFS${if (silenciado) ", micrófono silenciado por Android" else ""})")
            return null
        }
    }

    private fun db(nivel: Float) = (20 * log10(nivel.coerceAtLeast(1f) / 32768f)).toInt()

    /** Barra de volumen en vivo: de −60 a −12 dBFS. */
    private fun mostrarNivel(nivel: Float) {
        val n = ((db(nivel) + 60) / 4).coerceIn(0, 12)
        runOnUiThread { medidor.text = "▮".repeat(n) + "▯".repeat(12 - n) }
    }
}
