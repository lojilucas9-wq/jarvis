package com.jarvis.asistente.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.asistente.ui.Tema.dp

/** Piezas de las pantallas (textos, tarjetas, botones, filas, interruptores), todas con el estilo de [Tema]. */
class Piezas(val ctx: Context) {
    fun dp(v: Number) = dp(ctx, v)

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, arriba: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dp(arriba) }

    fun columna(espacio: Int = 0) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; if (espacio > 0) dividerPadding = espacio }
    fun fila() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun texto(t: CharSequence, tam: Float = 15f, color: Int = Tema.TEXTO, titulo: Boolean = false) = TextView(ctx).apply {
        text = t; textSize = tam; setTextColor(color)
        typeface = if (titulo) Tema.titulos(ctx) else Tema.cuerpo(ctx)
        setLineSpacing(0f, 1.15f)
    }

    /** Etiqueta chica en mayúsculas y letra de máquina («PRÓXIMA ALARMA»). */
    fun etiqueta(t: String, color: Int = Tema.TEXTO_2) = TextView(ctx).apply {
        text = t.uppercase(); textSize = 10f; setTextColor(color); typeface = Tema.mono(ctx); letterSpacing = 0.12f
    }

    fun mono(t: String, tam: Float = 13f, color: Int = Tema.ORO) = TextView(ctx).apply {
        text = t; textSize = tam; setTextColor(color); typeface = Tema.mono(ctx)
    }

    /** Encabezado de una pestaña: etiqueta dorada y título grande. */
    fun encabezado(etq: String, titulo: String) = columna().apply {
        setPadding(dp(22), dp(20), dp(22), dp(8))
        addView(etiqueta(etq, Tema.ORO).apply { textSize = 11f })
        addView(texto(titulo, 28f, Tema.ORO, titulo = true))
    }

    fun tarjeta(borde: Int = Tema.BORDE, relleno: Int = 14) = columna().apply {
        background = Tema.caja(ctx, Tema.TARJETA, borde)
        setPadding(dp(relleno), dp(relleno - 2), dp(relleno), dp(relleno - 2))
    }

    fun seccion(t: String) = etiqueta(t).apply { setPadding(dp(4), dp(14), 0, dp(6)) }

    private fun boton(t: String, fondo: Int, borde: Int?, color: Int, alto: Int, accion: () -> Unit) = Button(ctx).apply {
        text = t; isAllCaps = false; textSize = 15f; setTextColor(color); typeface = Tema.cuerpo(ctx)
        background = Tema.caja(ctx, fondo, borde, 12)
        stateListAnimator = null; minHeight = dp(alto); minimumHeight = dp(alto)
        setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { accion() }
    }

    fun botonOro(t: String, accion: () -> Unit) = boton(t, Tema.ORO, null, Tema.FONDO, 48, accion).apply { typeface = Tema.titulos(ctx); textSize = 16f }
    fun botonBorde(t: String, color: Int = Tema.ORO, accion: () -> Unit) =
        boton(t, 0, if (color == Tema.ORO) Tema.BORDE_ORO else (color and 0x00FFFFFF) or 0x73000000, color, 46, accion)
    fun botonGuiones(t: String, accion: () -> Unit) = boton(t, 0, null, Tema.ORO, 46, accion).apply {
        background = Tema.caja(ctx, 0, Tema.BORDE_ORO, 12, guiones = true)
    }

    /** Botón de solo ícono (44 dp, para el dedo). */
    fun botonIcono(tipo: Icono.Tipo, color: Int, descripcion: String, borde: Boolean = false, accion: () -> Unit) = ImageView(ctx).apply {
        setImageDrawable(Icono(tipo, color))
        contentDescription = descripcion
        setPadding(dp(11), dp(9), dp(11), dp(9))
        if (borde) background = Tema.caja(ctx, 0, (color and 0x00FFFFFF) or 0x73000000, 10)
        isClickable = true; isFocusable = true
        setOnClickListener { accion() }
        layoutParams = LinearLayout.LayoutParams(dp(46), dp(40)).apply { leftMargin = dp(8) }
    }

    /** Fila de una lista: título, subtítulo y algo a la derecha (LISTO, interruptor, flecha…). */
    fun filaLista(titulo: String, sub: String?, derecha: View?, ultimo: Boolean = false, colorSub: Int = Tema.TEXTO_2, alTocar: (() -> Unit)? = null): View {
        val cont = columna()
        val f = fila().apply { setPadding(0, dp(12), 0, dp(12)); minimumHeight = dp(52) }
        val textos = columna()
        textos.addView(texto(titulo, 15f))
        if (!sub.isNullOrEmpty()) textos.addView(texto(sub, 12f, colorSub))
        f.addView(textos, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (derecha != null) f.addView(derecha)
        cont.addView(f)
        if (!ultimo) cont.addView(View(ctx).apply { setBackgroundColor(0x24A7B4CC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        if (alTocar != null) { cont.isClickable = true; cont.isFocusable = true; cont.setOnClickListener { alTocar() } }
        return cont
    }

    fun flecha() = ImageView(ctx).apply { setImageDrawable(Icono(Icono.Tipo.FLECHA, Tema.TEXTO_2)); layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)) }
    fun listo(ok: Boolean) = mono(if (ok) "LISTO" else "FALTA", 11f, if (ok) Tema.ORO else Tema.CORAL)

    /** Grupo con etiqueta y una tarjeta con filas dentro. */
    fun grupo(contenedor: LinearLayout, titulo: String, vararg filas: View) {
        contenedor.addView(seccion(titulo))
        val t = columna().apply { background = Tema.caja(ctx, Tema.TARJETA, Tema.BORDE); setPadding(dp(14), 0, dp(14), 0) }
        filas.forEach { t.addView(it) }
        contenedor.addView(t)
    }

    /** Interruptor dorado (encendido) o gris (apagado). */
    inner class Interruptor(var encendido: Boolean, descripcion: String, val alCambiar: (Boolean) -> Unit) : View(ctx) {
        private val pinta = Paint(Paint.ANTI_ALIAS_FLAG)
        private var pos = if (encendido) 1f else 0f
        init {
            contentDescription = descripcion; isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(30)).apply { leftMargin = dp(10) }
            setOnClickListener {
                encendido = !encendido
                ValueAnimator.ofFloat(pos, if (encendido) 1f else 0f).apply {
                    duration = 160; addUpdateListener { pos = it.animatedValue as Float; invalidate() }
                }.start()
                alCambiar(encendido)
            }
        }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val col = if (encendido) Tema.ORO else Tema.APAGADO
            pinta.style = Paint.Style.FILL; pinta.color = if (encendido) 0x26E9B949 else 0
            val r = RectF(1f, 1f, w - 1, h - 1)
            c.drawRoundRect(r, h / 2, h / 2, pinta)
            pinta.style = Paint.Style.STROKE; pinta.strokeWidth = dp(1).toFloat(); pinta.color = col
            c.drawRoundRect(r, h / 2, h / 2, pinta)
            pinta.style = Paint.Style.FILL
            val rad = h / 2 - dp(4)
            c.drawCircle(dp(4) + rad + pos * (w - 2 * (dp(4) + rad)), h / 2, rad, pinta)
        }
    }

    /** Chip chico de estado (VOZ · Dave). */
    fun chip(etq: String, valor: String) = columna().apply {
        background = Tema.caja(ctx, Tema.TARJETA, Tema.BORDE, 12)
        setPadding(dp(10), dp(9), dp(10), dp(9))
        addView(etiqueta(etq))
        addView(texto(valor, 14f).apply { typeface = Tema.titulos(ctx); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
    }

    fun espacio(alto: Int) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(alto)) }

    fun marco() = FrameLayout(ctx)
}
