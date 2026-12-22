package com.jarvis.asistente.gestos

import android.graphics.Bitmap
import android.media.Image

/** YUV_420_888 de la cámara → Bitmap (a mitad de tamaño: alcanza para ver la mano y es 4 veces más rápido). */
object Yuv {
    fun aBitmap(img: Image): Bitmap {
        val w = img.width / 2; val h = img.height / 2
        val y = img.planes[0]; val u = img.planes[1]; val v = img.planes[2]
        val yb = y.buffer; val ub = u.buffer; val vb = v.buffer
        val px = IntArray(w * h)
        for (j in 0 until h) {
            val fy = j * 2
            for (i in 0 until w) {
                val fx = i * 2
                val yy = (yb.get(fy * y.rowStride + fx * y.pixelStride).toInt() and 0xff) - 16
                val uvIdx = (fy / 2) * u.rowStride + (fx / 2) * u.pixelStride
                val uu = (ub.get(uvIdx).toInt() and 0xff) - 128
                val vv = (vb.get((fy / 2) * v.rowStride + (fx / 2) * v.pixelStride).toInt() and 0xff) - 128
                val c = 1192 * maxOf(yy, 0)
                val r = ((c + 1634 * vv) shr 10).coerceIn(0, 255)
                val g = ((c - 833 * vv - 400 * uu) shr 10).coerceIn(0, 255)
                val b = ((c + 2066 * uu) shr 10).coerceIn(0, 255)
                px[j * w + i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
