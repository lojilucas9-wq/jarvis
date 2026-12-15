package com.jarvis.asistente.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator

/** Ondas doradas que salen del centro mientras suena la alarma, con una nota musical al medio. */
class Ondas(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val nota = Icono(Icono.Tipo.MUSICA, Tema.ORO)
    private var t = 0f
    private val reloj = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); reloj.start() }
    override fun onDetachedFromWindow() { reloj.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = minOf(width, height) / 2f
        p.strokeWidth = Tema.dp(context, 2).toFloat()
        for (k in 0..1) {
            val f = (t + k * 0.5f) % 1f
            p.color = (Tema.ORO and 0x00FFFFFF) or (((1f - f) * 0.9f * 255).toInt() shl 24)
            c.drawCircle(cx, cy, r * (0.3f + 0.7f * f), p)
        }
        p.color = Tema.ORO
        p.maskFilter = BlurMaskFilter(r * 0.15f, BlurMaskFilter.Blur.OUTER)
        c.drawCircle(cx, cy, r * 0.52f, p)
        p.maskFilter = null
        c.drawCircle(cx, cy, r * 0.52f, p)
        val n = (r * 0.36f).toInt()
        nota.setBounds((cx - n / 2).toInt(), (cy - n / 2).toInt(), (cx + n / 2).toInt(), (cy + n / 2).toInt())
        nota.draw(c)
    }
}
