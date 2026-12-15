package com.jarvis.asistente.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.cerebro.Cerebro
import com.jarvis.asistente.cerebro.Gemini
import com.jarvis.asistente.despertador.Despertador
import com.jarvis.asistente.despertador.Recordatorios
import com.jarvis.asistente.modelos.Modelos
import com.jarvis.asistente.servicio.JarvisService

/** Pestaña Inicio: el núcleo con el estado de la escucha, la última orden y lo que viene hoy. */
class PaginaInicio(private val a: MainActivity) {
    private val pz = a.pz
    private lateinit var nucleo: Nucleo
    private lateinit var saludo: TextView
    private lateinit var bateria: TextView
    private lateinit var estado: TextView
    private lateinit var ayuda: TextView
    private lateinit var aviso: LinearLayout
    private lateinit var avisoTexto: TextView
    private lateinit var chips: LinearLayout
    private lateinit var ultimaFrase: TextView
    private lateinit var ultimaTipo: TextView
    private lateinit var marcas: LinearLayout
    private lateinit var hoyTexto: TextView
    private lateinit var hoyHora: TextView

    fun vista(): View {
        val col = pz.columna().apply { setPadding(pz.dp(18), pz.dp(18), pz.dp(18), pz.dp(18)) }

        val cab = pz.fila().apply { setPadding(pz.dp(4), 0, pz.dp(4), 0) }
        val izq = pz.columna()
        izq.addView(pz.texto("JARVIS", 22f, Tema.ORO, titulo = true).apply { letterSpacing = 0.32f })
        saludo = pz.etiqueta("").apply { textSize = 11f }
        izq.addView(saludo)
        cab.addView(izq, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bateria = pz.mono("", 11f).apply {
            background = Tema.caja(a, 0, Tema.BORDE_ORO, 999); setPadding(pz.dp(10), pz.dp(5), pz.dp(10), pz.dp(5))
        }
        cab.addView(bateria)
        col.addView(cab)

        nucleo = Nucleo(a).apply {
            isClickable = true; isFocusable = true
            setOnClickListener { a.tocarNucleo() }
            setOnLongClickListener { a.apagarEscucha(); true }
        }
        col.addView(nucleo, LinearLayout.LayoutParams(pz.dp(240), pz.dp(240)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = pz.dp(18) })
        estado = pz.texto("", 24f, titulo = true).apply { gravity = Gravity.CENTER }
        col.addView(estado, pz.lp(arriba = 12))
        ayuda = pz.texto("", 13f, Tema.TEXTO_2).apply { gravity = Gravity.CENTER }
        col.addView(ayuda, pz.lp(arriba = 2))

        aviso = pz.tarjeta(0x73FF8E72).apply {
            isClickable = true; isFocusable = true; setOnClickListener { a.mostrar(3) }
        }
        avisoTexto = pz.texto("", 14f, Tema.CORAL)
        aviso.addView(avisoTexto)
        col.addView(aviso, pz.lp(arriba = 16))

        chips = pz.fila()
        col.addView(chips, pz.lp(arriba = 16))

        val ultima = pz.tarjeta(Tema.BORDE_ORO)
        ultima.addView(pz.etiqueta("Última orden", Tema.ORO))
        ultimaFrase = pz.texto("", 15f)
        ultima.addView(ultimaFrase, pz.lp(arriba = 6))
        val pie = pz.fila()
        ultimaTipo = pz.mono("", 11f, Tema.TEXTO_2)
        pie.addView(ultimaTipo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        marcas = pz.fila()
        marcas.addView(pz.botonIcono(Icono.Tipo.TILDE, Tema.ORO, "Funcionó", borde = true) { a.marcar(true) })
        marcas.addView(pz.botonIcono(Icono.Tipo.CRUZ, Tema.CORAL, "No funcionó", borde = true) { a.marcar(false) })
        pie.addView(marcas)
        ultima.addView(pie, pz.lp(arriba = 6))
        col.addView(ultima, pz.lp(arriba = 12))

        val hoy = pz.tarjeta().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            isClickable = true; isFocusable = true; setOnClickListener { a.mostrar(1) } }
        hoy.addView(pz.etiqueta("Hoy").apply { setPadding(0, 0, pz.dp(12), 0) })
        hoyTexto = pz.texto("", 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        hoy.addView(hoyTexto, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hoyHora = pz.mono("", 13f)
        hoy.addView(hoyHora)
        col.addView(hoy, pz.lp(arriba = 10))
        return col
    }

    fun actualizar() {
        saludo.text = "${Formato.saludo()} · ${Formato.hora(System.currentTimeMillis())}".uppercase()
        val bm = a.getSystemService(android.os.BatteryManager::class.java)
        bateria.text = "● ${bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)}%"

        val (est, txt, ayu, color) = when {
            !JarvisService.activo -> Quad(Nucleo.Estado.APAGADO, "Apagado", "Toque el núcleo para encender a JARVIS.", Tema.APAGADO)
            JarvisService.microfonoPausado -> Quad(Nucleo.Estado.PAUSA, "En pausa", "Micrófono cerrado. Toque para reanudar.", Tema.CORAL)
            JarvisService.enConversacion -> Quad(Nucleo.Estado.ATENDIENDO, "En conversación", "Háblele sin decir «Jarvis». Para terminar: «gracias».", Tema.ORO_CLARO)
            JarvisService.atendiendo -> Quad(Nucleo.Estado.ATENDIENDO, "Atendiendo", "Lo escucho, señor.", Tema.ORO_CLARO)
            else -> Quad(Nucleo.Estado.ESCUCHANDO, "Escuchando", "Diga «Jarvis». Toque para pausar; mantenga para apagar.", Tema.ORO)
        }
        nucleo.estado = est
        nucleo.contentDescription = "$txt. Tocar para cambiar"
        estado.text = txt; estado.setTextColor(color); ayuda.text = ayu

        val faltan = a.permisosFaltantes()
        aviso.visibility = if (faltan > 0) View.VISIBLE else View.GONE
        avisoTexto.text = if (faltan == 1) "Falta 1 permiso para que todo funcione. Toque para verlo." else "Faltan $faltan permisos para que todo funcione. Toque para verlos."

        chips.removeAllViews()
        val voz = if (Modelos.instalado(a, Modelos.Modelo.VOZ_DAVE)) "Dave" else "Sistema"
        val cerebro = when { Gemini.activo(a) -> "Gemini"; Cerebro.disponible(a) -> "Gemma"; else -> "Reglas" }
        val alarma = Despertador.lista(a).firstOrNull()?.let { Formato.hora(it.cuando) } ?: "—"
        listOf("Voz" to voz, "Cerebro" to cerebro, "Alarma" to alarma).forEachIndexed { i, (e, v) ->
            chips.addView(pz.chip(e, v), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = pz.dp(8) })
        }

        val frase = JarvisService.ultimaFrase
        if (frase != null) {
            ultimaFrase.text = "«${frase.replaceFirstChar { it.uppercase() }}»"; ultimaFrase.setTextColor(Tema.TEXTO)
            ultimaTipo.text = JarvisService.ultimaAccion ?: ""
            marcas.visibility = View.VISIBLE
        } else {
            ultimaFrase.text = "Todavía nada. Diga «Jarvis» y pídale algo."; ultimaFrase.setTextColor(Tema.TEXTO_2)
            ultimaTipo.text = ""; marcas.visibility = View.GONE
        }

        val r = Recordatorios.lista(a).firstOrNull { it.cuando > System.currentTimeMillis() }
        if (r != null) {
            hoyTexto.text = r.texto.replaceFirstChar { it.uppercase() }; hoyTexto.setTextColor(Tema.TEXTO)
            hoyHora.text = if (Formato.dia(r.cuando) == "Hoy") Formato.hora(r.cuando) else "${Formato.diaCorto(r.cuando)} ${Formato.hora(r.cuando)}"
        } else {
            hoyTexto.text = "Sin recordatorios pendientes"; hoyTexto.setTextColor(Tema.TEXTO_2); hoyHora.text = ""
        }
    }

    private data class Quad(val e: Nucleo.Estado, val t: String, val a: String, val c: Int)
}
