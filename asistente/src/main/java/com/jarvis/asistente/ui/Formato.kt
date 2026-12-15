package com.jarvis.asistente.ui

import java.util.Calendar
import java.util.Locale

/** Fechas y horas como las diría una persona: «Hoy», «Mañana», «miércoles 16», «en 3 h 05 min». */
object Formato {
    private val es = Locale.forLanguageTag("es-AR")

    fun hora(ms: Long): String = Calendar.getInstance().apply { timeInMillis = ms }.let {
        "%02d:%02d".format(it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE))
    }

    private fun diaDelAno(c: Calendar) = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)

    fun dia(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val hoy = Calendar.getInstance()
        val manana = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        return when (diaDelAno(c)) {
            diaDelAno(hoy) -> "Hoy"
            diaDelAno(manana) -> "Mañana"
            else -> "${c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, es)} ${c.get(Calendar.DAY_OF_MONTH)}"
        }
    }

    /** Día corto para listas: «Hoy», «Mañana», «Mié». */
    fun diaCorto(ms: Long): String = dia(ms).let { d ->
        if (d == "Hoy" || d == "Mañana") d else d.take(3).replaceFirstChar { it.uppercase() }
    }

    fun falta(ms: Long): String {
        val min = ((ms - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
        return if (min < 60) "en $min min" else "en ${min / 60} h %02d min".format(min % 60)
    }

    fun saludo(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Buenos días, señor"
        in 12..19 -> "Buenas tardes, señor"
        else -> "Buenas noches, señor"
    }
}
