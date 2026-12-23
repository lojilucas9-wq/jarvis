package com.jarvis.asistente.documentos

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import com.jarvis.asistente.servicio.ModoDictado
import com.jarvis.asistente.ui.Piezas
import com.jarvis.asistente.ui.Tema

/** La hoja a la vista mientras se dicta: muestra lo escrito al instante. Se cierra sola al guardar. */
class DictadoActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var pz: Piezas
    private lateinit var hoja: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pz = Piezas(this)
        val raiz = pz.columna().apply { setBackgroundColor(Tema.FONDO) }
        raiz.addView(pz.encabezado("Dictando", "Documento nuevo"))
        hoja = pz.columna().apply { setPadding(pz.dp(22), pz.dp(8), pz.dp(22), pz.dp(20)) }
        scroll = ScrollView(this).apply { addView(hoja) }
        raiz.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val pie = pz.columna().apply { setPadding(pz.dp(18), pz.dp(8), pz.dp(18), pz.dp(12)) }
        pie.addView(pz.texto("«punto y aparte» · «título…» · «borrá lo último» · «leeme» · «corregilo» · «listo, guardalo»", 12f, Tema.TEXTO_2))
        pie.addView(pz.botonOro("Guardar y abrir en Word") { ModoDictado.actual?.guardarYa() }, pz.lp(arriba = 8))
        raiz.addView(pie)
        raiz.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars()); v.setPadding(b.left, b.top, b.right, b.bottom); ins
        }
        setContentView(raiz)
    }

    override fun onResume() {
        super.onResume()
        ModoDictado.alCambiar = { ui.post { dibujar() } }
        dibujar()
    }

    override fun onPause() { ModoDictado.alCambiar = null; super.onPause() }

    private fun dibujar() {
        val b = ModoDictado.actual?.borrador ?: run { finish(); return }
        hoja.removeAllViews()
        val l = b.lista()
        if (l.isEmpty()) hoja.addView(pz.texto("Hable cuando quiera, señor. Lo que diga aparece aquí.", 15f, Tema.TEXTO_2))
        l.forEach { p ->
            val t = when (p.nivel) { 1 -> pz.texto(p.texto, 24f, Tema.ORO, titulo = true); 2 -> pz.texto(p.texto, 19f, Tema.ORO, titulo = true); else -> pz.texto(p.texto, 16f) }
            hoja.addView(t, pz.lp(arriba = 10))
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
