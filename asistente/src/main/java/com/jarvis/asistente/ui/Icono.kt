package com.jarvis.asistente.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Íconos de línea dibujados en código (cuadro de 24 x 24), del color que se pida. */
class Icono(private val tipo: Tipo, color: Int, private val grosor: Float = 1.6f) : Drawable() {
    enum class Tipo { NUCLEO, ALARMA, MEMORIA, AJUSTES, BASURA, FLECHA, MUSICA, CANDADO, MAS, TILDE, CRUZ }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = color
    }

    fun color(c: Int) { p.color = c; invalidateSelf() }

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) / 24f
        c.save()
        c.translate(b.left + (b.width() - 24 * s) / 2, b.top + (b.height() - 24 * s) / 2)
        c.scale(s, s)
        p.strokeWidth = grosor
        val r = Path()
        when (tipo) {
            Tipo.NUCLEO -> { r.addCircle(12f, 12f, 8f, Path.Direction.CW); r.addCircle(12f, 12f, 3f, Path.Direction.CW) }
            Tipo.ALARMA -> {
                r.addCircle(12f, 13f, 7f, Path.Direction.CW)
                r.moveTo(12f, 9f); r.lineTo(12f, 13f); r.lineTo(14.5f, 15f)
                r.moveTo(5f, 4f); r.lineTo(3f, 6f); r.moveTo(19f, 4f); r.lineTo(21f, 6f)
            }
            Tipo.MEMORIA -> {
                r.addArc(RectF(6f, 4f, 18f, 16f), 135f, 270f)
                r.moveTo(7.8f, 14.2f); r.lineTo(9f, 15.2f); r.lineTo(9f, 18f); r.lineTo(15f, 18f); r.lineTo(15f, 15.2f); r.lineTo(16.2f, 14.2f)
                r.moveTo(10f, 21f); r.lineTo(14f, 21f)
            }
            Tipo.AJUSTES -> {
                r.moveTo(4f, 7f); r.lineTo(14f, 7f); r.moveTo(18f, 7f); r.lineTo(20f, 7f)
                r.moveTo(4f, 17f); r.lineTo(8f, 17f); r.moveTo(12f, 17f); r.lineTo(20f, 17f)
                r.addCircle(16f, 7f, 2f, Path.Direction.CW); r.addCircle(10f, 17f, 2f, Path.Direction.CW)
            }
            Tipo.BASURA -> {
                r.moveTo(5f, 7f); r.lineTo(19f, 7f); r.moveTo(10f, 7f); r.lineTo(10f, 5f); r.lineTo(14f, 5f); r.lineTo(14f, 7f)
                r.moveTo(7f, 7f); r.lineTo(8f, 19f); r.lineTo(16f, 19f); r.lineTo(17f, 7f)
            }
            Tipo.FLECHA -> { r.moveTo(9f, 6f); r.lineTo(15f, 12f); r.lineTo(9f, 18f) }
            Tipo.MUSICA -> {
                r.moveTo(9f, 18f); r.lineTo(9f, 6f); r.lineTo(19f, 4f); r.lineTo(19f, 16f)
                r.addCircle(7f, 18f, 2f, Path.Direction.CW); r.addCircle(17f, 16f, 2f, Path.Direction.CW)
            }
            Tipo.CANDADO -> {
                r.addRoundRect(RectF(5f, 10f, 19f, 20f), 2f, 2f, Path.Direction.CW)
                r.moveTo(8f, 10f); r.lineTo(8f, 7f); r.arcTo(RectF(8f, 3f, 16f, 11f), 180f, 180f); r.lineTo(16f, 10f)
            }
            Tipo.MAS -> { r.moveTo(12f, 5f); r.lineTo(12f, 19f); r.moveTo(5f, 12f); r.lineTo(19f, 12f) }
            Tipo.TILDE -> { r.moveTo(5f, 12.5f); r.lineTo(10f, 17f); r.lineTo(19f, 7f) }
            Tipo.CRUZ -> { r.moveTo(6f, 6f); r.lineTo(18f, 18f); r.moveTo(18f, 6f); r.lineTo(6f, 18f) }
        }
        c.drawPath(r, p)
        c.restore()
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { p.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
