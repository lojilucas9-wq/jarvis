package com.jarvis.asistente.grabar

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.jarvis.asistente.util.Registro
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Grabador de audio («grabá un audio» / «pará la grabación»). Usa el micrófono que JARVIS ya tiene
 * abierto con su aviso fijo; guarda en Grabaciones/JARVIS. Máximo [MAX_MIN] minutos.
 */
object Grabadora {
    const val MAX_MIN = 120
    private var rec: MediaRecorder? = null
    private var fd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var desde = 0L
    @Volatile var activa = false; private set

    @Synchronized
    fun empezar(ctx: Context): Boolean {
        if (activa) return true
        val app = ctx.applicationContext
        val v = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "Grabación " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date()) + ".m4a")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Recordings/JARVIS")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        return try {
            val u = app.contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IllegalStateException("sin archivo")
            uri = u
            val f = app.contentResolver.openFileDescriptor(u, "rw")!!.also { fd = it }
            rec = MediaRecorder(app).apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44_100); setAudioEncodingBitRate(128_000)
                setMaxDuration(MAX_MIN * 60_000)
                setOnInfoListener { _, que, _ -> if (que == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) terminar(app) }
                setOutputFile(f.fileDescriptor)
                prepare(); start()
            }
            desde = System.currentTimeMillis(); activa = true
            true
        } catch (e: Exception) {
            Registro.anotar(app, "Grabadora", "ERROR al empezar: ${e.javaClass.simpleName}: ${e.message}")
            soltar(); uri?.let { try { app.contentResolver.delete(it, null, null) } catch (_: Exception) {} }; uri = null
            false
        }
    }

    /** Corta y guarda. Devuelve los segundos grabados, o null si no había nada o falló. */
    @Synchronized
    fun terminar(ctx: Context): Int? {
        if (!activa) return null
        val seg = ((System.currentTimeMillis() - desde) / 1000).toInt()
        val ok = try { rec?.stop(); true } catch (e: Exception) { Registro.anotar(ctx, "Grabadora", "ERROR al terminar: ${e.javaClass.simpleName}"); false }
        soltar()
        val u = uri; uri = null
        if (u != null) try {
            if (ok) ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            else ctx.contentResolver.delete(u, null, null)
        } catch (_: Exception) {}
        if (ok) Registro.anotar(ctx, "Grabadora", "Guardado un audio de $seg s")
        return if (ok) seg else null
    }

    private fun soltar() {
        activa = false
        try { rec?.release() } catch (_: Exception) {}
        rec = null
        try { fd?.close() } catch (_: Exception) {}
        fd = null
    }
}
