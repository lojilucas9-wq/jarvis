package com.jarvis.asistente.util

/**
 * Resumen por día del registro, para la semana de uso real (Fase 5): detecciones, órdenes,
 * posibles falsas alarmas, errores, cierres y gasto de batería. Solo cuenta líneas del registro,
 * que ya no tiene contenido privado, así que el resumen tampoco lo tiene.
 */
object Resumen {
    private class Dia {
        var detecciones = 0; var ordenes = 0; var silencios = 0; var ajenas = 0; var sinTexto = 0
        var desconocidas = 0; var hechas = 0; var rechazadas = 0
        var gemma = 0; var gemini = 0; var geminiFallo = 0
        var alarmas = 0; var recordatorios = 0
        var bien = 0; var mal = 0
        var errores = 0; var cierres = 0; var cortesSistema = 0
        var gasto = 0; var minutos = 0L
        var horasEscucha = 0
        val ejemplosError = LinkedHashSet<String>()
    }

    private val linea = Regex("""^(\d{4}-\d{2}-\d{2}) (\d{2}):(\d{2}):\d{2} \[([^\]]+)] (.*)$""")
    private val bateria = Regex("""Batería (\d+)%( \(cargando\))?""")

    fun hacer(registro: String, dias: Int = 7): String {
        val porDia = sortedMapOf<String, Dia>()
        var ultBat: Int? = null; var ultMin: Long? = null; var ultDia: String? = null
        for (l in registro.lineSequence()) {
            val m = linea.matchEntire(l) ?: continue
            val (fecha, hh, mm, parte, txt) = m.destructured
            val d = porDia.getOrPut(fecha) { Dia() }
            when {
                "«Jarvis» detectado" in txt -> d.detecciones++
                txt.startsWith("Orden escuchada") -> d.ordenes++
                txt.startsWith("Silencio después del saludo") -> d.silencios++
                txt.startsWith("Voz: ajena") || txt.startsWith("Voz de la orden: ajena") -> d.ajenas++
                txt.startsWith("Reconocedor sin texto") -> d.sinTexto++
                txt.startsWith("desconocida:") -> d.desconocidas++
                txt.contains(": hecha") -> d.hechas++
                txt.contains(": rechazada") -> d.rechazadas++
                parte == "Cerebro" && txt.startsWith("Pensó en") -> d.gemma++
                parte == "Cerebro" && txt.startsWith("Gemini (") -> d.gemini++
                parte == "Cerebro" && txt.startsWith("Gemini no respondió") -> d.geminiFallo++
                txt.startsWith("Suena la alarma") -> d.alarmas++
                parte == "Recordatorio" -> d.recordatorios++
                "marcada como funcionó" in txt -> d.bien++
                "marcada como NO funcionó" in txt -> d.mal++
                txt.startsWith("Se cerró sin que la apagaran") || parte == "Vigía" -> d.cortesSistema++
                txt.startsWith("Sigue encendida") -> d.horasEscucha++
            }
            if (parte == "CIERRE") { d.cierres++; d.ejemplosError += txt.take(220) }
            else if ("ERROR" in txt) { d.errores++; d.ejemplosError += "[$parte] ${txt.take(80)}" }
            // Batería: se mide la bajada entre dos lecturas seguidas sin cargador.
            bateria.find(txt)?.let { b ->
                val nivel = b.groupValues[1].toInt()
                val cargando = b.groupValues[2].isNotEmpty()
                val min = hh.toLong() * 60 + mm.toLong()
                if (!cargando && ultBat != null && ultDia == fecha && ultMin != null && min > ultMin!! && nivel <= ultBat!!) {
                    d.gasto += ultBat!! - nivel; d.minutos += min - ultMin!!
                }
                if (cargando) { ultBat = null; ultMin = null } else { ultBat = nivel; ultMin = min; ultDia = fecha }
            }
        }
        if (porDia.isEmpty()) return "El registro está vacío."
        val sb = StringBuilder("Resumen de JARVIS (últimos ${minOf(dias, porDia.size)} días con registro)\n")
        val total = Dia()
        for ((fecha, d) in porDia.entries.toList().takeLast(dias)) {
            sb.append("\n").append(fecha).append('\n')
            sb.append("· «Jarvis»: ${d.detecciones} veces; ${d.silencios} sin orden después (posibles falsas alarmas)\n")
            sb.append("· Órdenes oídas: ${d.ordenes}; hechas: ${d.hechas}; sin entender: ${d.desconocidas}; rechazadas: ${d.rechazadas}\n")
            if (d.ajenas > 0) sb.append("· Voces ajenas: ${d.ajenas}\n")
            if (d.gemma + d.gemini + d.geminiFallo > 0)
                sb.append("· Cerebro: Gemma ${d.gemma}, Gemini ${d.gemini}${if (d.geminiFallo > 0) " (Gemini falló ${d.geminiFallo})" else ""}\n")
            if (d.alarmas + d.recordatorios > 0) sb.append("· Alarmas sonadas: ${d.alarmas}; recordatorios: ${d.recordatorios}\n")
            if (d.bien + d.mal > 0) sb.append("· Marcadas por usted: ${d.bien} bien, ${d.mal} mal\n")
            if (d.minutos >= 60) sb.append("· Batería: ${"%.1f".format(d.gasto * 60.0 / d.minutos)} %/h sin cargar (medido en ${d.minutos / 60} h)\n")
            if (d.errores + d.cierres + d.cortesSistema > 0)
                sb.append("· Problemas: ${d.errores} errores, ${d.cierres} cierres de la app, ${d.cortesSistema} cortes del sistema\n")
            d.ejemplosError.take(3).forEach { sb.append("    - ").append(it).append('\n') }
            total.detecciones += d.detecciones; total.silencios += d.silencios; total.ordenes += d.ordenes
            total.hechas += d.hechas; total.desconocidas += d.desconocidas; total.bien += d.bien; total.mal += d.mal
            total.errores += d.errores; total.cierres += d.cierres; total.cortesSistema += d.cortesSistema
            total.gasto += d.gasto; total.minutos += d.minutos
        }
        sb.append("\nTotal: ${total.detecciones} «Jarvis», ${total.silencios} posibles falsas alarmas, ${total.ordenes} órdenes, " +
            "${total.hechas} hechas, ${total.desconocidas} sin entender, ${total.bien} bien / ${total.mal} mal, " +
            "${total.errores + total.cierres} errores, ${total.cortesSistema} cortes")
        if (total.minutos >= 60) sb.append(", batería ${"%.1f".format(total.gasto * 60.0 / total.minutos)} %/h")
        return sb.append('\n').toString()
    }
}
