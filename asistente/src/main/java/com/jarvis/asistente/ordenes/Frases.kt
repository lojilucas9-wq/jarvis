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
    val DESPEDIDA = listOf(
        "De nada, señor.", "Cuando quiera, señor.", "A su servicio, señor.", "Para eso estoy, señor.",
        "Un placer, señor.", "Aquí estaré si me necesita, señor.", "Siempre a su disposición, señor.")
    fun despedida() = una(DESPEDIDA)

    /** «Nada», «olvidalo». */
    val CANCELAR = listOf("Como diga, señor.", "Entendido, señor.", "Muy bien, señor.", "Sin problema, señor.")
    fun cancelar() = una(CANCELAR)

    /** Orden que todavía no sabe cumplir. */
    val NOSE = listOf(
        "Disculpe, señor, todavía no sé hacer eso.",
        "Me temo que eso aún no está en mis capacidades, señor.",
        "Lamento decirle que eso todavía no lo sé hacer, señor.")
    fun noSe() = una(NOSE)

    /** No entendió palabras. */
    val ANOTADO = listOf("Anotado, señor.", "Lo recordaré, señor.", "Queda guardado, señor.", "No lo olvidaré, señor.")
    fun anotado() = una(ANOTADO)

    val ANOTADOLISTA = listOf("Anotado, señor.", "A la lista, señor.", "Agregado, señor.")
    val APAGAR = listOf("Hasta luego, señor. Me apago.", "Me retiro, señor. Enciéndame cuando me necesite.", "Como ordene, señor. Fuera de servicio.")
    fun apagar() = una(APAGAR)

    fun anotadoLista() = una(ANOTADOLISTA)

    val BUENASNOCHES = listOf("Que descanse, señor.", "Buenas noches, señor. Que duerma bien.", "Descanse, señor. Yo me quedo de guardia.")
    fun buenasNoches() = una(BUENASNOCHES)

    val BUENOSDIAS = listOf("Buenos días, señor.", "Muy buenos días, señor.", "Buenos días, señor. A sus órdenes.")
    fun buenosDias() = una(BUENOSDIAS)

    val UNMOMENTO = listOf("Un momento, señor.", "Permítame pensarlo, señor.", "Déjeme ver, señor.")
    fun unMomento() = una(UNMOMENTO)

    val WHATSAPPLISTO = listOf("Todo listo, señor.", "Ya está, señor. Revíselo y envíelo cuando quiera.", "Listo para enviar, señor.")
    fun whatsappListo() = una(WHATSAPPLISTO)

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

    val NOENTENDI = listOf("Disculpe, señor, no le entendí.", "¿Perdón, señor?", "¿Podría repetirlo, señor?")
    fun noEntendi() = una(NOENTENDI)

    /** Saludo cuando hace rato que no se habla con JARVIS (más de 2 horas). */
    fun saludoDelMomento(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 6..11 -> "Buenos días, señor."
        in 12..19 -> "Buenas tardes, señor."
        else -> "Buenas noches, señor."
    }

    /** Frases fijas: con la voz de Gemini se generan una sola vez y quedan guardadas en el teléfono. */
    val FIJAS: List<String> get() = (DESPEDIDA + APAGAR + CANCELAR + NOSE + ANOTADO + ANOTADOLISTA + BUENASNOCHES + BUENOSDIAS + UNMOMENTO + WHATSAPPLISTO + NOENTENDI +
        listOf("Aquí estoy, señor.", "Lo dejo, señor.", "Señor, desbloquee el teléfono para eso, por favor.", "Lo siento, señor, no pude hacerlo.")).distinct()

    val SALUDOS_DEL_MOMENTO = listOf("Buenos días, señor.", "Buenas tardes, señor.", "Buenas noches, señor.")
}
