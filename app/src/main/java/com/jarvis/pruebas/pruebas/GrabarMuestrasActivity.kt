package com.jarvis.pruebas.pruebas

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.TextView
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * Graba muestras cortas de «Jarvis» con la voz del usuario para mejorar el detector.
 * Las grabaciones quedan en el almacenamiento privado de la app hasta que el usuario decide guardarlas
 * en Descargas para enviarlas. No se suben a ningún sitio de forma automática.
 */
class GrabarMuestrasActivity : Activity() {
    private val id = "P3"
    private lateinit var estado: TextView
    private lateinit var guia: TextView
    @Volatile private var grabando = false
    private val pitido = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
    private val dir by lazy { File(filesDir, "muestras").apply { mkdirs() } }

    private val pasos = listOf(
        10 to "a medio metro, con voz normal",
        10 to "a unos dos metros, con voz normal",
        5 to "de cerca, rápido o en voz baja",
        5 to "con la TV o música de fondo, a un metro",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val p = Pantalla(this, "Grabar mis muestras de «Jarvis» (opcional)")
        p.texto("Sirve para entrenar el detector con tu voz real. Son 30 grabaciones de 2 segundos: " +
            "pulsas «Grabar», suena un pitido y dices «Jarvis» una vez.")
        p.texto("Privacidad: las grabaciones quedan solo en este teléfono. Si decides compartirlas, se guardan en un ZIP " +
            "en la carpeta Descargas y tú eliges enviarlo por el chat del proyecto (privado). No se suben al repositorio público.",
            negrita = true)
        guia = p.texto("", tam = 18f, negrita = true)
        p.boton("Grabar") { grabar() }
        p.boton("Borrar la última") { ultima()?.delete(); refrescar("Última grabación borrada.") }
        p.boton("Guardar ZIP en Descargas") { exportar() }
        p.boton("Borrar todas las grabaciones") { dir.listFiles()?.forEach { it.delete() }; refrescar("Grabaciones borradas.") }
        estado = p.texto("", tam = 14f)
        refrescar("")
    }

    private fun lista() = dir.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name } ?: emptyList()
    private fun ultima() = lista().lastOrNull()

    private fun refrescar(msg: String) {
        val n = lista().size
        var acumulado = 0
        var texto = "¡Listo! Ya tienes las 30. Pulsa «Guardar ZIP en Descargas»."
        for ((cant, desc) in pasos) {
            if (n < acumulado + cant) { texto = "Grabación ${n + 1} de 30: di «Jarvis» $desc."; break }
            acumulado += cant
        }
        guia.text = texto
        estado.text = "$msg\nGrabaciones guardadas: $n".trim()
    }

    @SuppressLint("MissingPermission")
    private fun grabar() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        if (grabando) return
        grabando = true
        estado.text = "Grabando… di «Jarvis» después del pitido"
        thread {
            val n = 2 * 16000
            val datos = ShortArray(n)
            var pico = 0
            try {
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 16000))
                pitido.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                Thread.sleep(200)
                rec.startRecording()
                var leidos = 0
                while (leidos < n) {
                    val r = rec.read(datos, leidos, n - leidos)
                    if (r <= 0) break
                    leidos += r
                }
                rec.stop(); rec.release()
                for (v in datos) pico = maxOf(pico, kotlin.math.abs(v.toInt()))
                val sig = (lista().mapNotNull { it.name.removePrefix("jarvis_").removeSuffix(".wav").toIntOrNull() }.maxOrNull() ?: 0) + 1
                val f = File(dir, "jarvis_%03d.wav".format(sig))
                if (pico < 600) {
                    runOnUiThread { refrescar("No se oyó nada (volumen muy bajo). Repite esta grabación.") }
                } else {
                    escribirWav(f, datos)
                    runOnUiThread { refrescar("Grabación guardada.") }
                }
            } catch (e: Exception) {
                runOnUiThread { refrescar("Error al grabar: ${e.message}") }
            } finally { grabando = false }
        }
    }

    private fun escribirWav(f: File, d: ShortArray) {
        val cuerpo = ByteBuffer.allocate(d.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        d.forEach { cuerpo.putShort(it) }
        val cab = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + d.size * 2); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(16000); putInt(32000)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(d.size * 2)
        }
        f.outputStream().use { it.write(cab.array()); it.write(cuerpo.array()) }
    }

    private fun exportar() {
        val archivos = lista()
        if (archivos.isEmpty()) { refrescar("Todavía no hay grabaciones."); return }
        try {
            val nombre = "jarvis_muestras_${System.currentTimeMillis() / 1000}.zip"
            val valores = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, nombre)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, valores)
                ?: throw RuntimeException("no se pudo crear el archivo")
            contentResolver.openOutputStream(uri).use { os: OutputStream? ->
                ZipOutputStream(os!!).use { z ->
                    for (f in archivos) { z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                }
            }
            Registro.anotar(this, id, "Muestras de voz guardadas en Descargas/$nombre (${archivos.size} grabaciones)")
            refrescar("Guardado en Descargas como $nombre. Envíalo por el chat del proyecto cuando quieras.")
        } catch (e: Exception) {
            refrescar("Error al guardar el ZIP: ${e.message}")
        }
    }

    override fun onDestroy() { pitido.release(); super.onDestroy() }
}
