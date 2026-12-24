package com.jarvis.asistente.ordenes

import java.util.Calendar

/**
 * La personalidad de JARVIS: un mayordomo británico, educado, con algo de humor seco.
 * Cada situación tiene varias frases y se elige una al azar para que no suene repetitivo.
 * Para cambiar o agregar frases, basta con editar estas listas.
 */
object Frases {
    private var ultima = ""

    fun una(lista: List<String>): String {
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

    /** Otra persona le habla a JARVIS y solo debe obedecer al señor. */
    val EXTRANO = listOf("Hola, extraño.", "Hola, extraño. Solo atiendo a mi señor.", "Hola, extraño. No reconozco su voz.")
    fun extrano() = una(EXTRANO)

    val NOENTENDI = listOf("Disculpe, señor, no le entendí.", "¿Perdón, señor?", "¿Podría repetirlo, señor?")
    fun noEntendi() = una(NOENTENDI)

    /** Saludo cuando hace rato que no se habla con JARVIS (más de 2 horas). */
    fun saludoDelMomento(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 6..11 -> "Buenos días, señor."
        in 12..19 -> "Buenas tardes, señor."
        else -> "Buenas noches, señor."
    }

    val ACTUALIZADO = listOf("Entendido, señor. Actualizo el dato.", "Tomo nota del cambio, señor.", "Corregido, señor.")
    fun actualizado() = una(ACTUALIZADO)

    // Comentarios propios (personalidad): JARVIS habla solo en algunos momentos del día.
    val TARDE = listOf("Señor, ya pasó la una de la mañana. Me permito sugerirle que descanse.",
        "Es muy tarde, señor. El teléfono seguirá aquí mañana.",
        "Señor, con todo respeto: a estas horas lo sensato sería dormir.")
    val BATERIA_BAJA = listOf("Señor, la batería está por debajo del quince por ciento. Quizá convenga enchufarme.",
        "Me quedo sin energía, señor: menos del quince por ciento.",
        "Señor, si no es molestia, necesito el cargador pronto.")
    val CARGANDO = listOf("Gracias, señor. Se agradece el alimento.", "Ah, energía. Muy amable, señor.",
        "Cargando, señor. Vuelvo a estar en forma enseguida.")
    val PANTALLA_LARGA = listOf("Señor, lleva dos horas seguidas con la pantalla. ¿Un descanso para la vista?",
        "Dos horas de pantalla, señor. Sus ojos le agradecerían una pausa.",
        "Señor, me permito recordarle que hace dos horas que no suelta el teléfono.")
    val PRIMER_DESBLOQUEO = listOf("Buenos días, señor. Que tenga una excelente jornada.", "Buenos días, señor. A sus órdenes para lo que necesite hoy.",
        "Buenos días, señor. Me alegra verlo.")

    /** Frases fijas: con la voz de Gemini se generan una sola vez y quedan guardadas en el teléfono. */
    val FIJAS: List<String> get() = (DESPEDIDA + APAGAR + CANCELAR + NOSE + ANOTADO + ANOTADOLISTA + BUENASNOCHES + BUENOSDIAS + UNMOMENTO + WHATSAPPLISTO + NOENTENDI + EXTRANO +
        ACTUALIZADO + TARDE + BATERIA_BAJA + CARGANDO + PANTALLA_LARGA + PRIMER_DESBLOQUEO +
        listOf("Aquí estoy, señor.", "Lo dejo, señor.", "Señor, desbloquee el teléfono para eso, por favor.", "Lo siento, señor, no pude hacerlo.",
            "No tengo nada anotado sobre eso, señor.", "No encuentro ninguna captura de pantalla, señor.", "No encuentro ninguna foto, señor.",
            "Auriculares conectados, señor. Lo escucho por aquí.", "Conexión con la computadora cerrada, señor.",
            "Señor, le llegó un archivo desde la computadora.", "Señor, le llegó un texto desde la computadora.",
            "Listo, señor. Le llegará cuando abra la página en la computadora.",
            "Gestos apagados, señor.", "Acepte el aviso de captura, señor, y muéstreme la mano.", "Acepte el aviso de captura, señor. Para llevar lo que tiene abierto y no solo una foto, elíjame como asistente del teléfono.")).distinct()

    val SALUDOS_DEL_MOMENTO = listOf("Buenos días, señor.", "Buenas tardes, señor.", "Buenas noches, señor.")
}
