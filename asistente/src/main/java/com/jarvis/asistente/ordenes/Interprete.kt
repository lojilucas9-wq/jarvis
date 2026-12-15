package com.jarvis.asistente.ordenes

import java.text.Normalizer

/** Nivel de riesgo de una acción (decisión de la Fase 1). */
enum class Riesgo { BAJO, MEDIO, ALTO }

/** Una orden ya entendida, lista para pasar por el guardián. */
sealed class Orden(val riesgo: Riesgo, val tipo: String) {
    object Hora : Orden(Riesgo.BAJO, "hora")
    object Fecha : Orden(Riesgo.BAJO, "fecha")
    object Bateria : Orden(Riesgo.BAJO, "batería")
    class Linterna(val encender: Boolean) : Orden(Riesgo.BAJO, "linterna")
    /** delta: +1 subir, -1 bajar; o nivel absoluto en % (0..100). */
    class Volumen(val delta: Int = 0, val nivel: Int? = null) : Orden(Riesgo.BAJO, "volumen")
    /** Cierra la conversación: «gracias», «eso es todo», «gracias amigo»… */
    object Despedida : Orden(Riesgo.BAJO, "despedida")
    /** «Nada», «olvidalo»: también cierra la conversación. */
    object Cancelar : Orden(Riesgo.BAJO, "cancelar")
    class Temporizador(val segundos: Int) : Orden(Riesgo.MEDIO, "temporizador")
    class Alarma(val hora: Int, val minuto: Int) : Orden(Riesgo.MEDIO, "alarma")
    /** Desactivar una alarma: a una hora concreta o, si no se dice, la próxima. */
    class QuitarAlarma(val hora: Int?, val minuto: Int?) : Orden(Riesgo.MEDIO, "desactivar alarma")
    class AbrirApp(val nombre: String) : Orden(Riesgo.MEDIO, "abrir app")
    /** Memoria local (etapa 4). Recordar es inofensivo; leer o borrar la memoria exige desbloquear. */
    class Recordar(val dato: String) : Orden(Riesgo.BAJO, "recordar")
    object QueRecuerdas : Orden(Riesgo.MEDIO, "leer memoria")
    /** que == null: olvidar todo. */
    class Olvidar(val que: String?) : Orden(Riesgo.MEDIO, "olvidar")
    /** Riesgo alto (etapa 5): JARVIS repite a quién y espera el «sí» antes de hacerlo. */
    class Llamar(val nombre: String) : Orden(Riesgo.ALTO, "llamar")
    /** Prepara el mensaje en WhatsApp; el señor es quien toca Enviar. mensaje == null: solo abre el chat. */
    class WhatsApp(val nombre: String, val mensaje: String?) : Orden(Riesgo.ALTO, "whatsapp")
    /** Respuesta de conversación libre de Gemma (no hace nada en el teléfono). */
    class Charla(val respuesta: String) : Orden(Riesgo.BAJO, "charla")
    object Desconocida : Orden(Riesgo.BAJO, "desconocida")
}

/**
 * Reglas fijas: convierten frases habituales en órdenes sin usar ningún modelo, al instante.
 * Lo que no entiende queda como [Orden.Desconocida] (en la etapa 4 se lo pasará a Gemma).
 */
object Interprete {

    fun normalizar(t: String): String =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[¿?¡!.,;]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private val NUMEROS = mapOf(
        "un" to 1, "uno" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6,
        "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12, "trece" to 13,
        "catorce" to 14, "quince" to 15, "dieciseis" to 16, "diecisiete" to 17, "dieciocho" to 18,
        "diecinueve" to 19, "veinte" to 20, "veinticinco" to 25, "treinta" to 30, "cuarenta" to 40,
        "cuarenta y cinco" to 45, "cincuenta" to 50, "sesenta" to 60, "noventa" to 90, "cien" to 100,
    )

    /** Número escrito con cifras o con palabras al comienzo de [s]. */
    private fun numero(s: String): Int? {
        Regex("^(\\d+)").find(s)?.let { return it.groupValues[1].toIntOrNull() }
        return NUMEROS.entries.sortedByDescending { it.key.length }.firstOrNull { s.startsWith(it.key + " ") || s == it.key }?.value
    }

    fun interpretar(texto: String): Orden {
        val t = normalizar(texto)
        fun tiene(vararg p: String) = p.any { Regex("\\b$it\\b").containsMatchIn(t) }

        // Llamadas y WhatsApp (antes que memoria y despedida: el mensaje puede decir «gracias»).
        contactos(texto, t)?.let { return it }

        // Memoria: se mira primero, porque lo que hay que recordar puede contener cualquier palabra.
        memoria(texto, t)?.let { return it }

        if (tiene("gracias", "eso es todo", "es todo", "nada mas", "chau", "chao", "hasta luego", "terminamos",
                "eso seria todo", "listo jarvis", "adios")) return Orden.Despedida
        if (t in setOf("nada", "cancelar", "cancela", "olvidalo", "dejalo", "nada nada", "no nada", "no", "ninguna")) return Orden.Cancelar

        if (tiene("linterna", "luz", "flash")) {
            val apagar = tiene("apaga", "apagar", "apague", "apagala", "desactiva", "desactivar")
            return Orden.Linterna(!apagar)
        }
        if (tiene("bateria", "carga")) return Orden.Bateria

        if (tiene("volumen", "sonido")) {
            Regex("(?:al|a|en) (\\d+)( por ciento| %)?").find(t)?.let {
                return Orden.Volumen(nivel = it.groupValues[1].toInt().coerceIn(0, 100))
            }
            if (tiene("maximo", "todo")) return Orden.Volumen(nivel = 100)
            if (tiene("baja", "bajar", "baje", "bajale", "menos")) return Orden.Volumen(delta = -1)
            return Orden.Volumen(delta = +1)
        }
        if (tiene("silencio", "silencia", "mute")) return Orden.Volumen(nivel = 0)

        if (tiene("temporizador", "timer", "cronometro", "avisame en", "aviseme en", "cuenta regresiva")) {
            duracion(t)?.let { return Orden.Temporizador(it) }
        }
        if (tiene("alarma", "alarmas", "despertador") && tiene("desactiva", "desactivar", "desactivame", "cancela",
                "cancelar", "cancelame", "borra", "borrar", "elimina", "eliminar", "quita", "quitar", "saca", "apaga", "apagar")) {
            val h = horaDe(t)
            return Orden.QuitarAlarma(h?.first, h?.second)
        }
        if (tiene("alarma", "despertame", "despiertame", "despierteme", "despertador")) {
            horaDe(t)?.let { (h, m) -> return Orden.Alarma(h, m) }
        }

        // Hora y fecha (después de alarma/temporizador, que también mencionan «hora»).
        if (tiene("que hora", "hora es", "decime la hora", "dime la hora", "la hora")) return Orden.Hora
        if (tiene("que dia", "que fecha", "fecha", "dia es hoy", "a cuanto estamos")) return Orden.Fecha

        Regex("^(?:jarvis )?(?:abri|abre|abrir|abrime|abreme|abra|lanza|inicia|ejecuta) (?:la app |la aplicacion |el |la )?(.+)$")
            .find(t)?.let { return Orden.AbrirApp(it.groupValues[1].trim()) }

        return Orden.Desconocida
    }

    /** «llamá a mamá», «mandale un WhatsApp a Juan diciendo que llego tarde». */
    private fun contactos(original: String, t: String): Orden? {
        val o = original.trim().replace(Regex("^[¿¡]+"), "").trimEnd('.', '!', '?')
        Regex("^(?:jarvis,?\\s+)?(?:mand[aá](?:le)?|envi[aá](?:le)?|escrib[ií](?:le)?|escribele|pon[eé]le)\\s+(?:un\\s+)?" +
            "(?:whatsapp|wasap|guasap|wpp|whats|mensaje(?:\\s+de\\s+whatsapp|\\s+por\\s+whatsapp)?)?\\s*(?:a|para)\\s+(.+?)" +
            "(?:(?:\\s+(?:dici[eé]ndo(?:le)?|que\\s+dice|que\\s+diga|que)[:,]?|:)\\s+(.+))?$", RegexOption.IGNORE_CASE).find(o)?.let { m ->
            val nombre = m.groupValues[1].trim().removeSuffix(" por whatsapp").trim()
            val msg = m.groupValues[2].trim().replace(Regex("^que\\s+", RegexOption.IGNORE_CASE), "")
                .takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
            // «escribile a» sin la palabra WhatsApp/mensaje también vale, pero debe tener nombre.
            if (nombre.isNotEmpty()) return Orden.WhatsApp(nombre, msg)
        }
        Regex("^(?:jarvis )?(?:llama|llamar|llamale|llamalo|llamala|llamame|marca|marcale|marcame|comunicame con|haceme una llamada|hace una llamada)(?: (?:a|al|con))? (.+)$")
            .find(t)?.let { m ->
                val nombre = m.groupValues[1].trim()
                if (nombre.isNotEmpty() && !nombre.startsWith("la atencion")) return Orden.Llamar(nombre)
            }
        return null
    }

    /** «recordá que…», «¿qué recordás de mí?», «olvidá que…», «olvidá todo». */
    private fun memoria(original: String, t: String): Orden? {
        val o = original.trim().replace(Regex("^[¿¡]+"), "")
        Regex("^(?:jarvis,? )?(?:record[aá]|recuerd[ae]|acord[aá]te|acu[eé]rdate|anot[aá]|anote|guard[aá]|guarde|memoriz[aá])(?: que| de que)? (.+)$",
            RegexOption.IGNORE_CASE).find(o)?.let { m ->
            val dato = m.groupValues[1].trim()
            if (normalizar(dato).split(" ").size >= 2) return Orden.Recordar(dato)
        }
        if (Regex("^(?:jarvis )?(?:olvida|olvide|borra|borre) (?:todo|toda la memoria|tu memoria|la memoria|lo que sabes)( de mi)?$").containsMatchIn(t))
            return Orden.Olvidar(null)
        Regex("^(?:jarvis,? )?(?:olvid[aá]|olvide|olv[ií]date de|borr[aá] de tu memoria)(?: que| lo de| de que)? (.+)$", RegexOption.IGNORE_CASE)
            .find(o)?.let { m -> if (!m.groupValues[1].contains("alarma")) return Orden.Olvidar(m.groupValues[1].trim()) }
        if (Regex("\\b(que (recordas|recuerdas|te acordas|sabes de mi|tenes anotado|tienes anotado|sabes sobre mi)|tu memoria)\\b").containsMatchIn(t))
            return Orden.QueRecuerdas
        return null
    }

    /** «5 minutos», «un minuto y medio», «media hora», «30 segundos», «1 hora». */
    private fun duracion(t: String): Int? {
        if (Regex("\\bmedia hora\\b").containsMatchIn(t)) return 30 * 60
        var total = 0
        var hubo = false
        Regex("(\\d+|[a-z]+(?: y cinco)?) (hora|horas|minuto|minutos|min|segundo|segundos|seg)\\b").findAll(t).forEach { m ->
            val n = numero(m.groupValues[1]) ?: return@forEach
            hubo = true
            total += n * when {
                m.groupValues[2].startsWith("hora") -> 3600
                m.groupValues[2].startsWith("min") -> 60
                else -> 1
            }
        }
        if (Regex("\\b(minuto|minutos) y medio\\b").containsMatchIn(t)) total += 30
        return if (hubo && total in 1..(24 * 3600)) total else null
    }

    /** «a las 7», «a las 7 y media», «a las 7:30», «a las 6 y cuarto de la tarde», «a las 19». */
    private fun horaDe(t: String): Pair<Int, Int>? {
        val m = Regex("\\b(?:a|de|para) las? (\\d{1,2}|[a-z]+)(?::(\\d{2})| y (media|cuarto|\\d{1,2}|[a-z]+))?").find(t) ?: return null
        var h = numero(m.groupValues[1]) ?: return null
        val min = when {
            m.groupValues[2].isNotEmpty() -> m.groupValues[2].toInt()
            m.groupValues[3] == "media" -> 30
            m.groupValues[3] == "cuarto" -> 15
            m.groupValues[3].isNotEmpty() -> numero(m.groupValues[3]) ?: 0
            else -> 0
        }
        if (h < 12 && Regex("\\bde la (tarde|noche)\\b|\\bpm\\b").containsMatchIn(t)) h += 12
        if (h == 12 && Regex("\\bde la (madrugada)\\b").containsMatchIn(t)) h = 0
        if (h !in 0..23 || min !in 0..59) return null
        return h to min
    }
}
