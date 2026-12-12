package com.jarvis.pruebas.util

import android.app.Activity
import android.graphics.Typeface
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Pequeño constructor de pantallas sin XML, para mantener la app de pruebas simple. */
class Pantalla(private val act: Activity, titulo: String) {
    val columna = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(32))
    }

    init {
        val scroll = ScrollView(act)
        scroll.addView(columna)
        act.setContentView(scroll)
        texto(titulo, tam = 22f, negrita = true)
    }

    fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    fun texto(t: String, tam: Float = 16f, negrita: Boolean = false): TextView {
        val tv = TextView(act).apply {
            text = t
            textSize = tam
            if (negrita) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(6))
            setTextIsSelectable(true)
        }
        columna.addView(tv)
        return tv
    }

    fun boton(t: String, accion: (View) -> Unit): Button {
        val b = Button(act).apply {
            text = t
            isAllCaps = false
            setOnClickListener(accion)
        }
        columna.addView(b)
        return b
    }
}
