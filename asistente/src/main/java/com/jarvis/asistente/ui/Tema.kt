package com.jarvis.asistente.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/**
 * Estilo de JARVIS: azul marino con dorado. Colores, letras y fondos en un solo lugar,
 * para que todas las pantallas se vean iguales.
 */
object Tema {
    val FONDO = Color.parseColor("#0B1A33")
    val FONDO_BARRA = Color.parseColor("#071226")
    val TARJETA = Color.parseColor("#D1132646")       // rgba(19,38,70,.82)
    val BORDE = Color.parseColor("#38A7B4CC")         // rgba(167,180,204,.22)
    val BORDE_ORO = Color.parseColor("#66E9B949")
    val ORO = Color.parseColor("#E9B949")
    val ORO_CLARO = Color.parseColor("#F5D27A")
    val TEXTO = Color.parseColor("#F4EEDC")
    val TEXTO_2 = Color.parseColor("#A7B4CC")
    val TEXTO_3 = Color.parseColor("#CBD3E2")
    val CORAL = Color.parseColor("#FF8E72")
    val APAGADO = Color.parseColor("#5F6F8E")

    private var titulos: Typeface? = null
    private var cuerpo: Typeface? = null
    private var mono: Typeface? = null

    private fun fuente(ctx: Context, archivo: String, peso: Int): Typeface = try {
        Typeface.Builder(ctx.assets, "fonts/$archivo").setFontVariationSettings("'wght' $peso").build()
    } catch (_: Exception) { Typeface.DEFAULT }

    fun titulos(ctx: Context) = titulos ?: fuente(ctx, "SpaceGrotesk.ttf", 600).also { titulos = it }
    fun cuerpo(ctx: Context) = cuerpo ?: fuente(ctx, "Inter.ttf", 400).also { cuerpo = it }
    fun mono(ctx: Context) = mono ?: fuente(ctx, "JetBrainsMono.ttf", 500).also { mono = it }

    fun dp(ctx: Context, v: Number) = (v.toFloat() * ctx.resources.displayMetrics.density).toInt()

    /** Rectángulo redondeado con relleno y borde (tarjetas, botones). */
    fun caja(ctx: Context, relleno: Int, borde: Int?, radio: Number = 14, guiones: Boolean = false) = GradientDrawable().apply {
        cornerRadius = dp(ctx, radio).toFloat()
        setColor(relleno)
        if (borde != null) {
            if (guiones) setStroke(dp(ctx, 1), borde, dp(ctx, 5).toFloat(), dp(ctx, 4).toFloat())
            else setStroke(dp(ctx, 1), borde)
        }
    }

    /** Fondo azul marino con una cuadrícula dorada muy tenue. */
    class Cuadricula(ctx: Context) : Drawable() {
        private val paso = dp(ctx, 26).toFloat()
        private val linea = Paint().apply { color = Color.argb(13, 233, 185, 73); strokeWidth = 1f }
        override fun draw(c: Canvas) {
            c.drawColor(FONDO)
            val b = bounds
            var x = b.left.toFloat(); while (x < b.right) { c.drawLine(x, b.top.toFloat(), x, b.bottom.toFloat(), linea); x += paso }
            var y = b.top.toFloat(); while (y < b.bottom) { c.drawLine(b.left.toFloat(), y, b.right.toFloat(), y, linea); y += paso }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }
}
