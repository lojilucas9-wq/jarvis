package com.jarvis.asistente.ui

import android.app.TimePickerDialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.despertador.Despertador
import com.jarvis.asistente.despertador.Recordatorios
import com.jarvis.asistente.util.Registro

/** Pestaña Alarmas: la próxima alarma en grande, la lista de alarmas y recordatorios, y el sonido. */
class PaginaAlarmas(private val a: MainActivity) {
    private val pz = a.pz

    fun vista(): View {
        val raiz = pz.columna()
        raiz.addView(pz.encabezado("Despertador", "Alarmas y recordatorios"))
        val col = pz.columna().apply { setPadding(pz.dp(18), 0, pz.dp(18), pz.dp(20)) }
        raiz.addView(col)
        val alarmas = Despertador.lista(a)

        // Próxima alarma, en grande.
        val prox = pz.tarjeta(Tema.BORDE_ORO, 18)
        prox.addView(pz.etiqueta("Próxima alarma", Tema.ORO))
        val p = alarmas.firstOrNull()
        if (p != null) {
            prox.addView(pz.texto(Formato.hora(p.cuando), 56f, Tema.ORO, titulo = true).apply { includeFontPadding = false })
            val respaldo = if (p.respaldo) " · es la de respaldo" else " · con respaldo 10 min después"
            prox.addView(pz.texto("${Formato.dia(p.cuando)} · ${Formato.falta(p.cuando)}$respaldo", 13f, Tema.TEXTO_2))
        } else {
            prox.addView(pz.texto("Sin alarmas", 30f, Tema.ORO, titulo = true))
            prox.addView(pz.texto("Toque «Nueva alarma» o diga «Jarvis, despertame a las 7».", 13f, Tema.TEXTO_2))
        }
        col.addView(prox, pz.lp(arriba = 8))

        if (!Despertador.puedeExacta(a)) {
            val f = pz.tarjeta(0x73FF8E72).apply { isClickable = true; setOnClickListener { a.mostrar(3) } }
            f.addView(pz.texto("Falta el permiso de alarmas exactas: la alarma podría sonar tarde. Toque para darlo en Ajustes.", 13f, Tema.CORAL))
            col.addView(f, pz.lp(arriba = 10))
        }

        if (alarmas.isNotEmpty()) {
            col.addView(pz.seccion("Alarmas de JARVIS · ${alarmas.size}"))
            alarmas.forEach { al ->
                val t = pz.tarjeta().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val tx = pz.columna()
                tx.addView(pz.texto(Formato.hora(al.cuando), 24f, Tema.ORO, titulo = true))
                val tipo = when { al.respaldo -> " · respaldo automático"; al.pospuesta -> " · pospuesta"; else -> "" }
                tx.addView(pz.texto("${Formato.dia(al.cuando)}$tipo", 12f, Tema.TEXTO_2))
                t.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                t.addView(pz.botonIcono(Icono.Tipo.BASURA, Tema.TEXTO_2, "Quitar la alarma de las ${Formato.hora(al.cuando)}") {
                    Despertador.quitarId(a, al.id)
                    Registro.anotar(a, "Despertador", "Alarma quitada desde la app")
                    a.refrescar()
                })
                col.addView(t, pz.lp(arriba = 8))
            }
        }

        val rec = Recordatorios.lista(a)
        col.addView(pz.seccion("Recordatorios · ${rec.size}"))
        val tr = pz.columna().apply { background = Tema.caja(a, Tema.TARJETA, Tema.BORDE); setPadding(pz.dp(14), pz.dp(4), pz.dp(6), pz.dp(4)) }
        if (rec.isEmpty()) tr.addView(pz.texto("No hay recordatorios. Diga «Jarvis, recordame en 20 minutos…».", 13f, Tema.TEXTO_2).apply { setPadding(0, pz.dp(10), 0, pz.dp(10)) })
        rec.forEachIndexed { i, r ->
            val f = pz.fila().apply { setPadding(0, pz.dp(4), 0, pz.dp(4)) }
            val cuando = if (Formato.dia(r.cuando) == "Hoy") Formato.hora(r.cuando) else "${Formato.diaCorto(r.cuando)}\n${Formato.hora(r.cuando)}"
            f.addView(pz.mono(cuando, 13f), LinearLayout.LayoutParams(pz.dp(70), ViewGroup.LayoutParams.WRAP_CONTENT))
            f.addView(pz.texto(r.texto.replaceFirstChar { it.uppercase() }, 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            f.addView(pz.botonIcono(Icono.Tipo.BASURA, Tema.TEXTO_2, "Quitar el recordatorio") {
                Recordatorios.quitarId(a, r.id); Registro.anotar(a, "Recordatorio", "Quitado desde la app"); a.refrescar()
            })
            tr.addView(f)
            if (i < rec.size - 1) tr.addView(View(a).apply { setBackgroundColor(0x24A7B4CC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        }
        col.addView(tr)

        // Sonido del despertador.
        val son = pz.tarjeta().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        son.addView(ImageView(a).apply { setImageDrawable(Icono(Icono.Tipo.MUSICA, Tema.ORO)) }, LinearLayout.LayoutParams(pz.dp(24), pz.dp(24)).apply { rightMargin = pz.dp(12) })
        val st = pz.columna()
        st.addView(pz.texto("Sonido del despertador", 14f))
        st.addView(pz.texto(Despertador.nombreSonido(a), 12f, Tema.TEXTO_2).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
        son.addView(st, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        son.addView(pz.botonBorde("Cambiar") { a.elegirSonido() })
        col.addView(son, pz.lp(arriba = 12))

        val botones = pz.fila()
        botones.addView(pz.botonOro("+ Nueva alarma") { nuevaAlarma() }, LinearLayout.LayoutParams(0, pz.dp(50), 1f))
        botones.addView(pz.botonBorde("Probar en 1 min", Tema.TEXTO) { probar() }, LinearLayout.LayoutParams(0, pz.dp(50), 1f).apply { leftMargin = pz.dp(8) })
        col.addView(botones, pz.lp(arriba = 12))
        col.addView(pz.texto("También por voz: «Jarvis, despertame a las 7».", 12f, Tema.TEXTO_2).apply { gravity = Gravity.CENTER }, pz.lp(arriba = 10))
        return raiz
    }

    private fun nuevaAlarma() {
        TimePickerDialog(a, android.R.style.Theme_Material_Dialog_Alert, { _, h, m ->
            Despertador.programar(a, h, m)
            Registro.anotar(a, "Despertador", "Alarma creada desde la app")
            a.refrescar()
        }, 7, 0, true).show()
    }

    private fun probar() {
        if (!Despertador.puedeExacta(a)) { a.aviso("Falta el permiso de alarmas exactas (en Ajustes)."); return }
        Despertador.programarEn(a, System.currentTimeMillis() + 60_000)
        Registro.anotar(a, "Despertador", "Alarma de prueba en 1 minuto")
        a.aviso("Alarma en 1 minuto. Puede bloquear el teléfono.")
        a.refrescar()
    }
}
