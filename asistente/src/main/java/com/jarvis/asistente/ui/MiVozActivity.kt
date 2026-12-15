package com.jarvis.asistente.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.util.Registro
import com.jarvis.asistente.voz.VozPropia
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * Graba la voz del señor para clonarla (voz propia de JARVIS). Son 8 frases leídas con calma.
 * Las grabaciones quedan en la memoria privada de la app hasta que él las guarda en Descargas
 * para subirlas a SU Google Drive / Colab. Nunca van al repositorio público.
 */
class MiVozActivity : Activity() {
    private val frases = listOf(
        "Buenos días, señor. Son las siete y media y el día está despejado.",
        "A sus órdenes. ¿Desea que le prepare algo más antes de salir?",
        "Me temo que la reunión empieza en diez minutos, señor.",
        "Todo listo. He anotado pan, leche y café en la lista de compras.",
        "Con gusto. La temperatura máxima de hoy será de veintiocho grados.",
        "Le recuerdo que mañana es el cumpleaños de su hermana.",
        "Entendido, señor. Bajo el volumen y apago las luces.",
        "Que descanse, señor. Su alarma está para mañana a las siete.",
    )
    private val dir by lazy { File(filesDir, "mi_voz").apply { mkdirs() } }
    private val FREC = 24_000
    @Volatile private var grabando = false
    private var pausamos = false
    private lateinit var pz: Piezas
    private lateinit var frase: TextView
    private lateinit var estado: TextView
    private lateinit var boton: TextView
    private var actual = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pz = Piezas(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.setBackgroundColor(Tema.FONDO)
        val col = pz.columna().apply { setPadding(pz.dp(18), 0, pz.dp(18), pz.dp(24)) }
        col.addView(pz.encabezado("Voz propia", "Grabar mi voz"))
        col.addView(pz.texto("Lea cada frase con calma, en un lugar sin ruido, con el teléfono a un palmo de la boca. " +
            "Use el tono con el que quiere que hable JARVIS. Toque «Grabar», lea la frase y toque «Listo».", 14f, Tema.TEXTO_2), pz.lp(arriba = 4))
        col.addView(pz.texto("Privacidad: las grabaciones quedan solo en este teléfono hasta que usted las guarda en Descargas. " +
            "Súbalas solo a su propio Google Drive para el cuaderno de Colab; no van al repositorio público.", 13f, Tema.TEXTO_3), pz.lp(arriba = 10))
        val t = pz.tarjeta()
        frase = pz.texto("", 20f, Tema.ORO, titulo = true).apply { gravity = Gravity.CENTER; setPadding(0, pz.dp(18), 0, pz.dp(18)) }
        t.addView(frase)
        col.addView(t, pz.lp(arriba = 16))
        boton = pz.botonOro("Grabar") { alternar() }
        col.addView(boton, pz.lp(arriba = 14))
        col.addView(pz.botonBorde("Repetir la anterior") { if (!grabando && actual > 0) { actual--; File(dir, nombre(actual)).delete(); refrescar("") } }, pz.lp(arriba = 8))
        col.addView(pz.botonBorde("Guardar ZIP en Descargas") { exportar() }, pz.lp(arriba = 8))
        col.addView(pz.botonBorde("Borrar mis grabaciones", Tema.CORAL) { dir.listFiles()?.forEach { it.delete() }; actual = 0; refrescar("Grabaciones borradas.") }, pz.lp(arriba = 8))
        estado = pz.texto("", 14f, Tema.TEXTO_2).apply { gravity = Gravity.CENTER }
        col.addView(estado, pz.lp(arriba = 12))
        val sv = ScrollView(this).apply { addView(col) }
        sv.setOnApplyWindowInsetsListener { v, ins -> val b = ins.getInsets(WindowInsets.Type.systemBars()); v.setPadding(0, b.top, 0, b.bottom); ins }
        setContentView(sv)
        actual = frases.indices.firstOrNull { !File(dir, nombre(it)).exists() } ?: frases.size
        refrescar("")
        // El micrófono lo usa la escucha de «Jarvis»: se pausa mientras se graba.
        if (JarvisService.activo) {
            pausamos = true
            startService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACCION_PAUSAR))
        }
    }

    override fun onDestroy() {
        grabando = false
        if (pausamos) startService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACCION_REANUDAR))
        super.onDestroy()
    }

    private fun nombre(i: Int) = "mi_voz_%02d.wav".format(i + 1)

    private fun refrescar(msg: String) {
        frase.text = if (actual < frases.size) "«${frases[actual]}»" else "¡Listo! Ya grabó las ${frases.size} frases."
        boton.text = if (grabando) "Listo" else if (actual < frases.size) "Grabar ${actual + 1} de ${frases.size}" else "Todo grabado"
        estado.text = msg
    }

    @SuppressLint("MissingPermission")
    private fun alternar() {
        if (grabando) { grabando = false; return }
        if (actual >= frases.size) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        grabando = true
        refrescar("Grabando… lea la frase y toque «Listo».")
        val i = actual
        thread {
            val min = AudioRecord.getMinBufferSize(FREC, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, FREC, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FREC))
            val datos = ShortArray(FREC * 20)
            var n = 0
            try {
                Thread.sleep(250) // que la pausa de la escucha libere el micrófono
                rec.startRecording()
                while (grabando && n < datos.size) { val r = rec.read(datos, n, minOf(2048, datos.size - n)); if (r <= 0) break; n += r }
            } catch (e: Exception) {
                runOnUiThread { grabando = false; refrescar("Error al grabar: ${e.message}") }; return@thread
            } finally { try { rec.stop() } catch (_: Exception) {}; rec.release() }
            grabando = false
            val audio = datos.copyOf(n)
            val pico = audio.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 0
            runOnUiThread {
                when {
                    n < FREC * 2 -> refrescar("Muy corta. Grábela de nuevo.")
                    pico < 1500 -> refrescar("Se oyó muy bajo. Acérquese un poco y grábela de nuevo.")
                    pico > 32000 -> refrescar("Se saturó (muy fuerte). Aléjese un poco y grábela de nuevo.")
                    else -> { escribirWav(File(dir, nombre(i)), audio); actual = i + 1; refrescar("Guardada (${n / FREC} s).") }
                }
            }
        }
    }

    private fun escribirWav(f: File, d: ShortArray) {
        val cuerpo = ByteBuffer.allocate(d.size * 2).order(ByteOrder.LITTLE_ENDIAN); d.forEach { cuerpo.putShort(it) }
        val cab = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + d.size * 2); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(FREC); putInt(FREC * 2)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(d.size * 2)
        }
        f.outputStream().use { it.write(cab.array()); it.write(cuerpo.array()) }
    }

    private fun exportar() {
        val archivos = dir.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name } ?: emptyList()
        if (archivos.size < 4) { refrescar("Grabe al menos 4 frases primero."); return }
        try {
            val nombre = "jarvis_mi_voz.zip"
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, nombre); put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw RuntimeException("no se pudo crear el archivo")
            contentResolver.openOutputStream(uri).use { os ->
                ZipOutputStream(os!!).use { z ->
                    archivos.forEach { f -> z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                    // Las frases exactas que dice JARVIS, para que el cuaderno las genere con esta voz.
                    z.putNextEntry(ZipEntry("frases_jarvis.txt"))
                    z.write(VozPropia.frasesParaGenerar().joinToString("\n").toByteArray()); z.closeEntry()
                }
            }
            Registro.anotar(this, "Voz", "Grabaciones de voz propia guardadas en Descargas (${archivos.size} frases)")
            refrescar("Guardado en Descargas como $nombre. Súbalo a su Google Drive, en la carpeta «JARVIS».")
        } catch (e: Exception) { refrescar("Error al guardar el ZIP: ${e.message}") }
    }
}
