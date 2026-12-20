package com.jarvis.asistente.imagenes

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/**
 * Busca la última captura de pantalla o la última foto del teléfono (necesita el permiso de ver fotos).
 * No copia ni sube nada: solo devuelve la dirección de la imagen para pasársela a WhatsApp.
 */
object Imagenes {
    class Imagen(val uri: Uri, val fecha: Long, val tipo: String)

    fun ultima(ctx: Context, captura: Boolean): Imagen? {
        val col = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val proy = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.MIME_TYPE, MediaStore.Images.Media.RELATIVE_PATH, MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        val (where, args) = if (captura)
            "(${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} LIKE ?)" to
                arrayOf("%Screenshot%", "%Screenshot%")
        else
            "(${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?)" to
                arrayOf("DCIM/Camera%", "Pictures/JARVIS%")
        ctx.contentResolver.query(col, proy, where, args, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            if (c.moveToFirst()) {
                val id = c.getLong(0)
                return Imagen(ContentUris.withAppendedId(col, id), c.getLong(1) * 1000L, c.getString(2) ?: "image/*")
            }
        }
        return null
    }
}
