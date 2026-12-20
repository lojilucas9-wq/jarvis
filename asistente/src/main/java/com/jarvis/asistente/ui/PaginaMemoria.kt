package com.jarvis.asistente.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.contactos.Contactos
import com.jarvis.asistente.lista.Lista
import com.jarvis.asistente.memoria.Memoria
import com.jarvis.asistente.util.Registro

/** Pestaña Memoria: apodos de contactos y lo que JARVIS recuerda, con botón para borrar cada cosa. */
class PaginaMemoria(private val a: MainActivity) {
    private val pz = a.pz

    fun vista(): View {
        val raiz = pz.columna()
        raiz.addView(pz.encabezado("Lo que sabe de usted", "Lista, memoria y apodos"))
        val col = pz.columna().apply { setPadding(pz.dp(18), 0, pz.dp(18), pz.dp(20)) }
        raiz.addView(col)

        val priv = pz.tarjeta().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        priv.addView(ImageView(a).apply { setImageDrawable(Icono(Icono.Tipo.CANDADO, Tema.ORO)) }, LinearLayout.LayoutParams(pz.dp(26), pz.dp(26)).apply { rightMargin = pz.dp(12) })
        priv.addView(pz.texto("Todo se guarda solo en este teléfono. Con el teléfono bloqueado, JARVIS no lo dice en voz alta.", 13f, Tema.TEXTO_3),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(priv, pz.lp(arriba = 8))

        val cosas = Lista.items(a)
        col.addView(pz.seccion("Lista de compras · ${cosas.size}"))
        if (cosas.isEmpty()) col.addView(pz.texto("Vacía. Diga «Jarvis, anotá pan y leche».", 13f, Tema.TEXTO_2))
        else {
            val t = pz.columna().apply { background = Tema.caja(a, Tema.TARJETA, Tema.BORDE); setPadding(pz.dp(14), 0, pz.dp(6), 0) }
            cosas.forEachIndexed { i, c ->
                val f = pz.fila().apply { setPadding(0, pz.dp(2), 0, pz.dp(2)) }
                f.addView(pz.texto("·  $c", 15f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                f.addView(pz.botonIcono(Icono.Tipo.TILDE, Tema.ORO, "Ya compré $c") { Lista.quitarExacto(a, c); a.refrescar() })
                t.addView(f)
                if (i < cosas.size - 1) t.addView(View(a).apply { setBackgroundColor(0x24A7B4CC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            }
            col.addView(t)
            col.addView(pz.botonBorde("Vaciar la lista", Tema.CORAL) {
                a.dialogo().setTitle("¿Vaciar la lista?").setMessage("Se borran las ${cosas.size} cosas anotadas.")
                    .setPositiveButton("Vaciar") { _, _ -> Lista.vaciar(a); a.refrescar() }
                    .setNegativeButton("Cancelar", null).show()
            }, pz.lp(arriba = 8))
        }

        val apodos = Contactos.apodos(a).entries.sortedBy { it.key }
        col.addView(pz.seccion("Apodos · ${apodos.size}"))
        if (apodos.isNotEmpty()) {
            val t = pz.columna().apply { background = Tema.caja(a, Tema.TARJETA, Tema.BORDE); setPadding(pz.dp(14), 0, pz.dp(6), 0) }
            apodos.forEachIndexed { i, (apodo, dato) ->
                val f = pz.fila().apply { setPadding(0, pz.dp(8), 0, pz.dp(8)) }
                f.addView(TextView(a).apply {
                    text = apodo.take(1).uppercase(); gravity = Gravity.CENTER; textSize = 15f; setTextColor(Tema.ORO); typeface = Tema.titulos(a)
                    background = Tema.caja(a, 0, 0x80E9B949.toInt(), 999)
                }, LinearLayout.LayoutParams(pz.dp(38), pz.dp(38)).apply { rightMargin = pz.dp(12) })
                val tx = pz.columna()
                tx.addView(pz.texto("«$apodo»", 15f))
                tx.addView(pz.texto(dato.second, 12f, Tema.TEXTO_2))
                f.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                f.addView(pz.botonIcono(Icono.Tipo.BASURA, Tema.TEXTO_2, "Borrar el apodo $apodo") {
                    a.dialogo().setTitle("¿Borrar el apodo «$apodo»?").setMessage("El contacto sigue en su agenda; solo se borra el apodo.")
                        .setPositiveButton("Borrar") { _, _ -> Contactos.borrarApodo(a, apodo); a.refrescar() }
                        .setNegativeButton("Cancelar", null).show()
                })
                t.addView(f)
                if (i < apodos.size - 1) t.addView(View(a).apply { setBackgroundColor(0x24A7B4CC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            }
            col.addView(t)
        }
        col.addView(pz.botonGuiones("+ Agregar apodo desde la agenda") { a.elegirContacto() }, pz.lp(arriba = 8))

        val entradas = Memoria.entradas(a)
        val datos = entradas.map { it.texto }
        col.addView(pz.seccion("Lo que JARVIS recuerda · ${datos.size} de ${Memoria.MAXIMO}"))
        if (datos.isEmpty()) col.addView(pz.texto("Nada todavía. Diga «Jarvis, recordá que…».", 13f, Tema.TEXTO_2))
        // Se muestran los 100 más nuevos (con 1000 tarjetas la pantalla se pondría lenta).
        entradas.asReversed().take(100).forEach { e ->
            val d = e.texto
            val t = pz.tarjeta().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(pz.dp(14), pz.dp(4), pz.dp(6), pz.dp(4)) }
            val textos = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            textos.addView(pz.texto(d, 14f))
            Memoria.cuando(e.fecha).takeIf { it.isNotEmpty() }?.let { textos.addView(pz.texto(it.replaceFirstChar { c -> c.uppercase() }, 11f, Tema.TEXTO_2)) }
            t.addView(textos, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            t.addView(pz.botonIcono(Icono.Tipo.BASURA, Tema.TEXTO_2, "Olvidar este dato") {
                Memoria.borrar(a, d); Registro.anotar(a, "Memoria", "Dato borrado desde la app"); a.refrescar()
            })
            col.addView(t, pz.lp(arriba = 8))
        }
        if (datos.size > 100) col.addView(pz.texto("…y ${datos.size - 100} datos más antiguos.", 12f, Tema.TEXTO_2), pz.lp(arriba = 8))
        if (datos.isNotEmpty()) col.addView(pz.botonBorde("Olvidar todo", Tema.CORAL) {
            a.dialogo().setTitle("¿Olvidar todo?").setMessage("JARVIS borrará los ${datos.size} datos que recuerda. Los apodos no se tocan.")
                .setPositiveButton("Olvidar") { _, _ -> Memoria.olvidarTodo(a); Registro.anotar(a, "Memoria", "Todo olvidado desde la app"); a.refrescar() }
                .setNegativeButton("Cancelar", null).show()
        }, pz.lp(arriba = 12))
        col.addView(pz.texto("Por voz: «recordá que…» · «tené en cuenta que…» · «¿dónde dejé…?» · «olvidá todo».", 12f, Tema.TEXTO_2).apply { gravity = Gravity.CENTER }, pz.lp(arriba = 12))
        return raiz
    }
}
