package com.jarvis.asistente.ordenes

import java.util.Calendar

/**
 * La personalidad de JARVIS: un mayordomo británico, educado, con algo de humor seco.
 * Cada situación tiene varias frases y se elige una al azar para que no suene repetitivo.
 * Para cambiar o agregar frases, basta con editar estas listas.
 */
object Frases {
    private var ultima = ""

    private fun una(lista: List<String>): String {
        val opciones = lista.filter { it != ultima }.ifEmpty { lista }
        return opciones.random().also { ultima = it }
    }

    /** Al cerrar la conversación («gracias», «eso es todo», «gracias amigo»). */
    fun despedida() = una(listOf(
        "De nada, señor.", "Cuando quiera, señor.", "A su servicio, señor.", "Para eso estoy, señor.",
        "Un placer, señor.", "Aquí estaré si me necesita, señor.", "Siempre a su disposición, señor."))

    /** «Nada», «olvidalo». */
    fun cancelar() = una(listOf("Como diga, señor.", "Entendido, señor.", "Muy bien, señor.", "Sin problema, señor."))

    /** Orden que todavía no sabe cumplir. */
    fun noSe() = una(listOf(
        "Disculpe, señor, todavía no sé hacer eso.",
        "Me temo que eso aún no está en mis capacidades, señor.",
        "Lamento decirle que eso todavía no lo sé hacer, señor."))

    /** No entendió palabras. */
    fun anotado() = una(listOf("Anotado, señor.", "Lo recordaré, señor.", "Queda guardado, señor.", "No lo olvidaré, señor."))

    fun unMomento() = una(listOf("Un momento, señor.", "Permítame pensarlo, señor.", "Déjeme ver, señor."))

    fun whatsappListo() = una(listOf("Todo listo, señor.", "Ya está, señor. Revíselo y envíelo cuando quiera.", "Listo para enviar, señor."))

    /** Lo que contesta JARVIS a lo primero que dice el señor al despertar; null si no dijo nada. */
    fun respuestaDespertar(dicho: String?): String? {
        if (dicho.isNullOrBlank()) return null
        val t = Interprete.normalizar(dicho)
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            "buenas tardes" in t && h < 12 -> una(listOf("Buenas tardes, señor, aunque técnicamente aún es de mañana.", "Buenas tardes para usted también, señor. Ya era hora."))
            "buenas noches" in t && h in 5..19 -> "Buenas noches, señor... aunque el sol diría otra cosa."
            "buenos dias" in t || "buen dia" in t || "buenas" in t -> una(listOf("Buenos días tenga usted, señor.", "Muy buenos días, señor. Confío en que haya descansado.", "Buenos días, señor. Un placer tenerlo de vuelta."))
            "despierto" in t || "levantado" in t || "arriba" in t -> una(listOf("Me alegra oírlo, señor.", "Excelente noticia, señor.", "Celebro oírlo, señor. El día lo espera."))
            "cinco minutos" in t || "un rato mas" in t || "dejame dormir" in t -> "Me temo que el deber llama, señor. Igual le dejé una alarma de respaldo."
            else -> una(listOf("Muy bien, señor.", "Entendido, señor."))
        }
    }

    fun noEntendi() = una(listOf("Disculpe, señor, no le entendí.", "¿Perdón, señor?", "¿Podría repetirlo, señor?"))

    /** Saludo cuando hace rato que no se habla con JARVIS (más de 2 horas). */
    fun saludoDelMomento(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 6..11 -> "Buenos días, señor."
        in 12..19 -> "Buenas tardes, señor."
        else -> "Buenas noches, señor."
    }

    val SALUDOS_DEL_MOMENTO = listOf("Buenos días, señor.", "Buenas tardes, señor.", "Buenas noches, señor.")
}
