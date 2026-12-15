package com.jarvis.asistente.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * El núcleo de JARVIS en la pantalla de inicio: anillos que giran y un centro que late.
 * Dorado cuando escucha, más vivo cuando atiende una orden, coral en pausa y gris apagado.
 * Solo se anima mientras está a la vista.
 */
class Nucleo(ctx: Context) : View(ctx) {
    enum class Estado { APAGADO, ESCUCHANDO, ATENDIENDO, PAUSA }

    var estado = Estado.APAGADO
        set(v) { field = v; invalidate() }

    private val pinta = Paint(Paint.ANTI_ALIAS_FLAG)
    private val brillo = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val reloj = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 60_000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // el brillo difuso necesita dibujo por software

    override fun onAttachedToWindow() { super.onAttachedToWindow(); reloj.start() }
    override fun onDetachedFromWindow() { reloj.cancel(); super.onDetachedFromWindow() }

    private fun color() = when (estado) {
        Estado.ESCUCHANDO -> Tema.ORO
        Estado.ATENDIENDO -> Tema.ORO_CLARO
        Estado.PAUSA -> Tema.CORAL
        Estado.APAGADO -> Tema.APAGADO
    }

    private fun conAlfa(c: Int, a: Float) = (c and 0x00FFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24)

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 240f
        val cx = width / 2f; val cy = height / 2f
        val col = color()
        val vivo = estado != Estado.APAGADO
        val giro = if (vivo) t * 360f * (if (estado == Estado.ATENDIENDO) 6f else 3.3f) else 0f
        val segundos = t * 60f
        val ritmo = if (estado == Estado.ATENDIENDO) 1.1f else 2.6f
        val latido = if (vivo) (0.5f + 0.5f * sin(2 * PI * segundos / ritmo).toFloat()) else 0.3f

        pinta.style = Paint.Style.STROKE; pinta.strokeCap = Paint.Cap.ROUND; pinta.pathEffect = null

        // Anillo exterior: fino completo + trazos que giran.
        pinta.strokeWidth = 1f * s; pinta.color = conAlfa(col, 0.25f)
        c.drawCircle(cx, cy, 116 * s, pinta)
        c.save(); c.rotate(giro, cx, cy)
        pinta.strokeWidth = 2f * s; pinta.color = col
        pinta.pathEffect = DashPathEffect(floatArrayOf(60 * s, 30 * s, 8 * s, 30 * s), 0f)
        c.drawCircle(cx, cy, 116 * s, pinta)
        c.restore()

        // Anillo medio punteado y arco grueso, girando al revés.
        c.save(); c.rotate(-giro * 0.6f, cx, cy)
        pinta.strokeWidth = 1f * s; pinta.color = conAlfa(col, 0.5f)
        pinta.pathEffect = DashPathEffect(floatArrayOf(2 * s, 6 * s), 0f)
        c.drawCircle(cx, cy, 96 * s, pinta)
        pinta.pathEffect = null; pinta.strokeWidth = 3f * s; pinta.color = conAlfa(col, 0.85f)
        c.drawArc(RectF(cx - 84 * s, cy - 84 * s, cx + 84 * s, cy + 84 * s), 0f, 82f, false, pinta)
        c.restore()

        // Centro: resplandor que late y un aro brillante.
        val radio = 50 * s * (1f + 0.06f * latido)
        brillo.shader = RadialGradient(cx, cy, radio, conAlfa(col, 0.55f + 0.45f * latido), conAlfa(col, 0f), Shader.TileMode.CLAMP)
        brillo.style = Paint.Style.FILL
        c.drawCircle(cx, cy, radio, brillo)
        pinta.strokeWidth = 2f * s; pinta.color = col
        pinta.maskFilter = BlurMaskFilter(10 * s, BlurMaskFilter.Blur.OUTER)
        c.drawCircle(cx, cy, 24 * s, pinta)
        pinta.maskFilter = null
        c.drawCircle(cx, cy, 24 * s, pinta)
    }
}
