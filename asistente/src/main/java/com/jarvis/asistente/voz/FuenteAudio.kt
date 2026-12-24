package com.jarvis.asistente.voz

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Le pasa el audio al reconocedor por un tubo, en lugar de que abra él el micrófono. Así JARVIS también
 * tiene lo que se dijo y puede saber quién lo dijo. Con [grabado] manda ese audio en vez del micrófono
 * (para probar si el reconocedor del teléfono acepta audio de esta manera). [alOir] recibe una copia de cada
 * bloque de 80 ms, en el hilo del tubo.
 */
class FuenteAudio(private val ctx: Context, private val grabado: ShortArray? = null, private val alOir: ((ShortArray) -> Unit)? = null) {
    private val tubo = ParcelFileDescriptor.createPipe()
    /** Extremo que lee el reconocedor. */
    val lectura: ParcelFileDescriptor get() = tubo[0]
    private val datos = ShortArray(Recorte.FREC * 16)
    private var n = 0
    @Volatile private var sigue = true

    @SuppressLint("MissingPermission")
    fun empezar() {
        thread(name = "jarvis-tubo") {
            val salida = ParcelFileDescriptor.AutoCloseOutputStream(tubo[1])
            var rec: AudioRecord? = null
            try {
                val buf = ShortArray(640) // 40 ms
                val par = ShortArray(Detector.BLOQUE)
                var enPar = 0
                if (grabado == null) {
                    val min = AudioRecord.getMinBufferSize(Recorte.FREC, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Recorte.FREC, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, maxOf(min, Recorte.FREC))
                    val mic = if (Auricular.abierto) Auricular.entrada(ctx) else ctx.getSystemService(AudioManager::class.java)
                        .getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
                    mic?.let { rec.setPreferredDevice(it) }
                    rec.startRecording()
                }
                var p = 0
                while (sigue) {
                    val leidos = if (rec != null) rec.read(buf, 0, buf.size) else {
                        // Ritmo de tiempo real; al terminar la grabación sigue con silencio, como un micrófono.
                        Thread.sleep(40)
                        for (i in buf.indices) buf[i] = if (p < grabado!!.size) grabado[p++] else 0
                        buf.size
                    }
                    if (leidos <= 0) break
                    synchronized(datos) { val c = minOf(leidos, datos.size - n); buf.copyInto(datos, n, 0, c); n += c }
                    val b = ByteBuffer.allocate(leidos * 2).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until leidos) b.putShort(buf[i])
                    salida.write(b.array())
                    if (alOir != null) for (i in 0 until leidos) {
                        par[enPar++] = buf[i]
                        if (enPar == par.size) { enPar = 0; alOir.invoke(par.copyOf()) }
                    }
                }
            } catch (_: Exception) {
                // El reconocedor cerró su lado: ya no necesita más audio.
            } finally {
                try { rec?.stop() } catch (_: Exception) {}
                rec?.release()
                try { salida.close() } catch (_: Exception) {}
            }
        }
    }

    /** Lo grabado hasta ahora. */
    fun audio(): ShortArray = synchronized(datos) { datos.copyOf(n) }

    /** Deja de mandar audio: el reconocedor ve el final y da su resultado. */
    fun terminar() { sigue = false }

    fun cerrar() { sigue = false; try { tubo[0].close() } catch (_: Exception) {} }
}
