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
    /** «Jarvis, apagate»: se despide y apaga la escucha del todo (se reenciende desde la app o los ajustes rápidos). */
    object Apagar : Orden(Riesgo.BAJO, "apagar escucha")
    /** «Nada», «olvidalo»: también cierra la conversación. */
    object Cancelar : Orden(Riesgo.BAJO, "cancelar")
    class Temporizador(val segundos: Int) : Orden(Riesgo.MEDIO, "temporizador")
    /** Alarma propia de JARVIS (etapa 6). Crearla es inofensivo, incluso con el teléfono bloqueado. */
    class Alarma(val hora: Int, val minuto: Int) : Orden(Riesgo.BAJO, "alarma")
    object ListarAlarmas : Orden(Riesgo.BAJO, "listar alarmas")
    /** Clima: [dia] = días desde hoy (0 hoy, 1 mañana…); [dias] > 1 = pronóstico de varios días seguidos. */
    data class Clima(val dia: Int = 0, val dias: Int = 1) : Orden(Riesgo.BAJO, "clima")
    /** [cuando]: momento exacto (ms). El texto queda solo en el teléfono. */
    class Recordatorio(val cuando: Long, val texto: String) : Orden(Riesgo.BAJO, "recordatorio")
    object ListarRecordatorios : Orden(Riesgo.MEDIO, "listar recordatorios")
    object QuitarRecordatorios : Orden(Riesgo.MEDIO, "quitar recordatorios")
    /** Desactivar una alarma: a una hora concreta o, si no se dice, la próxima. */
    class QuitarAlarma(val hora: Int?, val minuto: Int?, val todas: Boolean = false) : Orden(Riesgo.MEDIO, "desactivar alarma")
    class AbrirApp(val nombre: String) : Orden(Riesgo.MEDIO, "abrir app")
    /** Cerrar una app por nombre; [nombre] null = todas, "" = la que esté en pantalla. */
    class CerrarApp(val nombre: String?) : Orden(Riesgo.MEDIO, "cerrar app")
    /** Pantalla de inicio del teléfono ([jarvis] = false) o el menú de JARVIS ([jarvis] = true). */
    class Inicio(val jarvis: Boolean) : Orden(Riesgo.BAJO, "inicio")
    /** Memoria local (etapa 4). Recordar es inofensivo; leer o borrar la memoria exige desbloquear. */
    class Recordar(val dato: String) : Orden(Riesgo.BAJO, "recordar")
    object QueRecuerdas : Orden(Riesgo.MEDIO, "leer memoria")
    /** Pregunta sobre algo que el señor contó («¿dónde dejé las llaves?»): se busca en la memoria. */
    class Consultar(val pregunta: String) : Orden(Riesgo.MEDIO, "consultar memoria")
    /** «Sacá una foto» / «una selfie»: cuenta 3-2-1 y la guarda en el álbum JARVIS. */
    class Foto(val selfie: Boolean) : Orden(Riesgo.MEDIO, "foto")
    /** «Mandale la última captura a Juan»: deja la imagen lista en el chat de WhatsApp; el señor toca Enviar. */
    class EnviarImagen(val nombre: String, val captura: Boolean) : Orden(Riesgo.ALTO, "enviar imagen")
    /** que == null: olvidar todo. */
    class Olvidar(val que: String?) : Orden(Riesgo.MEDIO, "olvidar")
    /** Riesgo alto (etapa 5): JARVIS repite a quién y espera el «sí» antes de hacerlo. */
    class Llamar(val nombre: String, val altavoz: Boolean = false) : Orden(Riesgo.ALTO, "llamar")
    /** Prepara el mensaje en WhatsApp; el señor es quien toca Enviar. mensaje == null: solo abre el chat. */
    class WhatsApp(val nombre: String, val mensaje: String?) : Orden(Riesgo.ALTO, "whatsapp")
    /** Teclas multimedia: accion = siguiente, anterior, pausa o seguir. Se hace sin decir nada. */
    class MusicaTecla(val accion: String) : Orden(Riesgo.BAJO, "música $accion")
    /** Busca y reproduce una canción, artista o lista. app = «spotify», «youtube»… o null (la que haya). */
    class MusicaBuscar(val busqueda: String, val app: String?) : Orden(Riesgo.MEDIO, "buscar música")
    /** Televisor por infrarrojo: tecla = encender, vol_mas, vol_menos, silencio, canal_mas, canal_menos, fuente,
     *  netflix, youtube, arriba, abajo, izquierda, derecha, ok, atras, inicio; o canal. */
    class Tele(val tecla: String, val veces: Int = 1, val canal: Int? = null) : Orden(Riesgo.BAJO, "televisor")
    /** «Buenas noches, Jarvis»: no molestar, pausa la música y dice la próxima alarma. */
    object ModoNoche : Orden(Riesgo.BAJO, "modo noche")
    /** «Buenos días»: quita el no molestar del modo noche. */
    object BuenosDias : Orden(Riesgo.BAJO, "buenos días")
    /** Lista de compras (queda solo en el teléfono). */
    class ListaAgregar(val cosas: List<String>) : Orden(Riesgo.BAJO, "lista agregar")
    object ListaLeer : Orden(Riesgo.BAJO, "lista leer")
    class ListaQuitar(val cosa: String) : Orden(Riesgo.BAJO, "lista quitar")
    object ListaVaciar : Orden(Riesgo.MEDIO, "lista vaciar")
    /** «¿Dónde estás?»: suena fuerte unos segundos para encontrar el teléfono. */
    object Buscame : Orden(Riesgo.BAJO, "buscar teléfono")
    /** Del teléfono a la computadora (puente Wi‑Fi): tipo = foto, captura o texto. */
    class MandarAPc(val que: String, val texto: String?) : Orden(Riesgo.MEDIO, "mandar a la computadora")
    /** Encender o apagar la conexión con la computadora. */
    class Computadora(val encender: Boolean) : Orden(Riesgo.MEDIO, "conexión computadora")
    /** Gestos con la mano (cámara de adelante + captura de pantalla → computadora). */
    class Gestos(val encender: Boolean) : Orden(Riesgo.MEDIO, "gestos")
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
    internal fun numero(s: String): Int? {
        Regex("^(\\d+)").find(s)?.let { return it.groupValues[1].toIntOrNull() }
        return NUMEROS.entries.sortedByDescending { it.key.length }.firstOrNull { s.startsWith(it.key + " ") || s == it.key }?.value
    }

    private val DIAS_SEMANA = listOf("domingo", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado")

    /** Para qué día piden el clima: «mañana», «pasado mañana», «el sábado», «en 3 días», «el fin de semana», «esta semana». */
    fun diaDelClima(t: String, hoy: java.util.Calendar = java.util.Calendar.getInstance()): Orden.Clima {
        fun tiene(p: String) = Regex("\\b(?:$p)\\b").containsMatchIn(t)
        val dow = hoy.get(java.util.Calendar.DAY_OF_WEEK) - 1 // 0 = domingo
        fun hasta(d: Int) = ((d - dow) + 7) % 7
        val enDias = Regex("\\ben (\\w+(?: y \\w+)?) dias\\b").find(t)?.groupValues?.get(1)?.let { numero(it) }
        val d = DIAS_SEMANA.indexOfFirst { tiene(it) }
        return when {
            tiene("fin de semana|finde") -> when (dow) { 6 -> Orden.Clima(0, 2); 0 -> Orden.Clima(0, 1); else -> Orden.Clima(hasta(6), 2) }
            tiene("proxima semana|semana que viene") -> Orden.Clima(1, 7)
            tiene("semana|proximos dias|siguientes dias|estos dias") -> Orden.Clima(0, 7)
            tiene("pasado manana") -> Orden.Clima(2)
            enDias != null -> Orden.Clima(enDias.coerceIn(0, 15))
            d >= 0 -> Orden.Clima(hasta(d))
            tiene("manana") && !tiene("esta manana|hoy") -> Orden.Clima(1)
            else -> Orden.Clima(0)
        }
    }

    /** Cómo suele escribir «Jarvis» el reconocedor en español. */
    private const val NOMBRE = "(?:jarvis|yarvis|jarbis|yarbis|harvis|harvy|harvey|jervis|yervis|charvis|garvis|yarviz|jarviz|llarvis|travis)"
    private val SOLO_NOMBRE = Regex("^(?:(?:hola|hey|oye|ey|che) )?$NOMBRE(?: $NOMBRE)*$")

    fun nombrado(texto: String) = Regex("\\bjarvis\\b|^$NOMBRE\\b").containsMatchIn(normalizar(texto))
    fun soloNombre(texto: String) = SOLO_NOMBRE.matches(normalizar(texto))

    fun interpretar(texto: String): Orden {
        // Con la tele o gente hablando, el reconocedor puede juntar ruido antes de la orden: si dijo «Jarvis»
        // en el medio, vale lo que viene después («…bla bla jarvis subí el volumen de la tele»).
        val t = normalizar(texto).let { n -> val i = n.lastIndexOf("jarvis "); if (i > 0) n.substring(i) else n }
        fun tiene(vararg p: String) = p.any { Regex("\\b$it\\b").containsMatchIn(t) }

        if (Regex("^(?:jarvis )?(?:activa|activar|prende|encende|inicia|empeza|abri)?(?: el| los)? ?(?:modo gestos?|gestos?(?: con la mano)?|modo iron man|control con la mano)$").containsMatchIn(t)
            && Regex("\\bgestos?\\b|iron man|con la mano").containsMatchIn(t) && !Regex("\\b(?:desactiva|apaga|termina|cerra|saca|quita)\\b").containsMatchIn(t)) return Orden.Gestos(true)
        if (Regex("^(?:jarvis )?(?:desactiva|desactivar|apaga|apagar|termina|terminar|cerra|cerrar|saca|quita|basta de)(?: el| los)? (?:modo gestos?|gestos?|modo iron man)$").containsMatchIn(t)) return Orden.Gestos(false)

        // Manejo del celular (dictado, redes, agenda, mapas, ajustes…): exigen la frase entera, por eso van primero.
        InterpreteCelular.interpretar(texto, t)?.let { return it }

        // Computadora (antes que imágenes y WhatsApp: «mandá la última foto a la compu»).
        computadora(texto, t)?.let { return it }

        // Imágenes: «mandale la última captura a Juan» (antes que WhatsApp), «sacá una foto».
        imagenes(t)?.let { return it }

        // Llamadas y WhatsApp (antes que memoria y despedida: el mensaje puede decir «gracias»).
        contactos(texto, t)?.let { return it }

        // Recordatorios («recordame en 20 minutos sacar la ropa»), antes que memoria y temporizador.
        recordatorio(texto, t)?.let { return it }
        if (tiene("que recordatorios", "mis recordatorios", "recordatorios tengo", "tengo recordatorios", "tengo algun recordatorio")) return Orden.ListarRecordatorios
        if (tiene("recordatorio", "recordatorios") && tiene("borra", "borrar", "quita", "quitar", "cancela", "cancelar", "elimina", "eliminar", "saca"))
            return Orden.QuitarRecordatorios
        if (tiene("clima", "que tiempo hace", "como esta el tiempo", "el pronostico", "pronostico", "temperatura", "va a llover",
                "llueve", "hace frio", "hace calor", "como esta el dia", "va a estar el tiempo", "va a estar el dia", "va a hacer frio",
                "va a hacer calor", "llovera", "hara frio", "hara calor", "tiempo para", "tiempo va a hacer", "lluvia")) return diaDelClima(t)

        // Lista de compras (antes que memoria: «anotá pan» va a la lista; «anotá que…» a la memoria).
        lista(texto, t)?.let { return it }

        // Memoria: se mira primero, porque lo que hay que recordar puede contener cualquier palabra.
        memoria(texto, t)?.let { return it }

        if (Regex("^(?:jarvis )?(?:buenas noches|me voy a dormir|me voy a acostar|hora de dormir|a dormir|modo noche|activa el modo noche)(?: jarvis)?$").containsMatchIn(t)
            || tiene("me voy a dormir", "modo noche")) return Orden.ModoNoche
        if (Regex("^(?:jarvis )?(?:buen dia|buenos dias)(?: jarvis)?$").containsMatchIn(t)) return Orden.BuenosDias
        if (tiene("donde estas", "donde esta el telefono", "donde esta el celular", "donde esta mi telefono", "donde esta mi celular",
                "busca el telefono", "busca el celular", "no encuentro el telefono", "no encuentro el celular", "hace ruido", "suena fuerte"))
            return Orden.Buscame
        // Preguntas sobre lo que el señor contó: «¿dónde dejé las llaves?», «¿cómo se llama mi vecino?».
        if (Regex("^(?:jarvis )?(?:te acordas |sabes |recordas )?(?:donde (?:deje|puse|guarde|estacione|quedo|quedaron|esta|estan)|como se llama|como se llaman|cuando (?:es|cae) el cumple|cual es (?:el|la|mi)|que te dije (?:de|sobre)|que sabes (?:de|sobre)|que te conte (?:de|sobre))\\b").containsMatchIn(t)
            && !tiene("donde estas", "donde estamos")) return Orden.Consultar(texto)

        // Televisor (antes que el volumen del teléfono: «subí el volumen de la tele»).
        tele(t)?.let { return it }
        inicioYCerrar(t)?.let { return it }

        if (Regex("^(?:(?:gracias|listo|bueno)(?: jarvis)? )?(?:jarvis )?(?:gracias jarvis|muchas gracias jarvis|gracias jarvis apagate|apagate|apaguese|apagarte|desconectate|desconectese|anda a dormir|deja de escuchar|apaga la escucha|apagar la escucha|fuera de servicio)(?: jarvis)?$").containsMatchIn(t))
            return Orden.Apagar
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
            return Orden.QuitarAlarma(h?.first, h?.second, todas = tiene("todas", "todos"))
        }
        if (tiene("que alarmas", "tengo alarmas", "tengo alguna alarma", "mis alarmas", "alarmas puestas", "alarmas tengo",
                "a que hora suena", "a que hora es la alarma", "a que hora es mi alarma")) return Orden.ListarAlarmas
        if (tiene("alarma", "despertame", "despiertame", "despierteme", "despertador")) {
            horaDe(t)?.let { (h, m) -> return Orden.Alarma(h, m) }
        }

        // Hora y fecha (después de alarma/temporizador, que también mencionan «hora»).
        if (tiene("que hora", "hora es", "decime la hora", "dime la hora", "la hora")) return Orden.Hora
        if (tiene("que dia", "que fecha", "fecha", "dia es hoy", "a cuanto estamos")) return Orden.Fecha

        musica(t)?.let { return it }

        Regex("^(?:jarvis )?(?:abri|abre|abrir|abrime|abreme|abra|lanza|inicia|ejecuta|entra a|entra en|entrame a|entrame en|anda a|ir a|abrite) (?:la app |la aplicacion |el |la |al )?(.+)$")
            .find(t)?.let { return Orden.AbrirApp(it.groupValues[1].trim()) }

        return Orden.Desconocida
    }

    private val PC = "(?:la |mi )?(?:compu|computadora|computador|pc|notebook|laptop|ordenador|maquina)"

    /** «mandá la última foto a la compu», «mandale a la compu: hola», «conectá la compu», «desconectá la compu». */
    private fun computadora(original: String, t: String): Orden? {
        if (Regex("^(?:jarvis )?(?:conecta|conectate a|conectame|conectar|prende|activa|abri) (?:la conexion (?:con|a) )?$PC$").containsMatchIn(t)) return Orden.Computadora(true)
        if (Regex("^(?:jarvis )?(?:desconecta|desconectate de|apaga|corta|cerra|desactiva) (?:la conexion (?:con|a) )?$PC$").containsMatchIn(t)) return Orden.Computadora(false)
        if (!Regex("\\b(?:compu|computadora|computador|pc|notebook|laptop|ordenador)\\b").containsMatchIn(t)) return null
        Regex("^(?:jarvis )?(?:manda|mandale|mandame|envia|enviale|pasa|pasale|pasame|tira|tirale|lleva|llevale|comparti)(?:la|lo)? (?:la |esa |esta )?(?:ultima |ultimas )?(captura(?: de pantalla)?|pantallazo|screenshot|foto|selfie|imagen|fotito)(?: que (?:saque|tome|hice))? (?:a|para|al|en) $PC$").find(t)?.let { m ->
            val tipo = m.groupValues[1]
            return Orden.MandarAPc(if (tipo.startsWith("captura") || tipo == "pantallazo" || tipo == "screenshot") "captura" else "foto", null)
        }
        // Texto: «mandale a la compu: …», «mandá a la compu que …», «escribí en la compu …» (se usa el original para conservar mayúsculas).
        val o = original.trim().replace(Regex("^[¿¡]+"), "")
        Regex("^(?:jarvis,?\\s+)?(?:mand[aá](?:le)?|envi[aá](?:le)?|pas[aá](?:le)?|escrib[ií](?:le)?|anot[aá])\\s+(?:a|en|para|al)\\s+(?:la\\s+|mi\\s+)?(?:compu|computadora|computador|pc|notebook|laptop|ordenador)[,:]?\\s+(?:(?:que|diciendo|el texto|esto)[,:]?\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(o)?.let { m ->
            return Orden.MandarAPc("texto", m.groupValues[1].trim().trimEnd('.'))
        }
        return null
    }

    /** «mandale la última captura a Juan», «pasale la foto a mamá», «sacá una foto», «sacate una selfie». */
    private fun imagenes(t: String): Orden? {
        Regex("^(?:jarvis )?(?:manda|mandale|mandasela|mandaselo|envia|enviale|enviasela|pasale|pasasela|pasa|comparti|compartile|compartisela)" +
            " (?:la |esa |esta )?(?:ultima |ultimas )?(captura(?: de pantalla)?|pantallazo|screenshot|foto|selfie|imagen|fotito)(?: que (?:saque|tome|hice|acabo de (?:sacar|tomar|hacer)))?" +
            " (?:a|para|al) (.+?)(?: (?:por|en) (?:whatsapp|wasap|guasap|wpp))?$").find(t)?.let { m ->
            val tipo = m.groupValues[1]
            val nombre = m.groupValues[2].trim()
            if (nombre.isNotEmpty()) return Orden.EnviarImagen(nombre, tipo.startsWith("captura") || tipo == "pantallazo" || tipo == "screenshot")
        }
        if (Regex("\\b(?:toma|tomame|saca|sacame|hace|haceme) (?:una )?captura\\b").containsMatchIn(t))
            return Orden.Charla("Haga la captura con los botones, señor, y después dígame: mandale la última captura a quien usted quiera.")
        val selfie = Regex("\\b(selfie|selfi|autofoto|camara (?:de adelante|frontal|delantera))\\b").containsMatchIn(t)
        if (Regex("^(?:jarvis )?(?:saca|sacame|sacanos|sacate|toma|tomame|tomanos|hace|haceme|hacete) (?:una |un )?(?:foto|fotito|fotografia|selfie|selfi|autofoto)\\b").containsMatchIn(t)
            || t.removePrefix("jarvis ") in setOf("una foto", "foto", "una selfie", "selfie"))
            return Orden.Foto(selfie)
        return null
    }

    /** «poné el canal 13», «subí el volumen de la tele», «cambiá de canal», «apagá la tele». */
    private fun tele(t: String): Orden? {
        val esTele = Regex("\\b(tele|televisor|television|tv|tevé|teve)\\b").containsMatchIn(t)
        val canal = Regex("\\bcanal\\b").containsMatchIn(t)
        if (!esTele && !canal) return null
        fun tiene(vararg p: String) = p.any { Regex("\\b$it\\b").containsMatchIn(t) }
        Regex("\\bcanal (?:numero )?(\\d{1,4}|[a-z]+(?: y [a-z]+)?)\\b").find(t)?.let { m ->
            numero(m.groupValues[1])?.let { return Orden.Tele("canal", canal = it) }
        }
        val num = "(\\d{1,3}|uno|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|quince|veinte|veinticinco|treinta|cuarenta|cincuenta)"
        var veces = Regex("\\b$num (?:veces|puntos|rayitas|niveles|toques)\\b").find(t)?.groupValues?.get(1)?.let { numero(it) } ?: 1
        if (tiene("volumen", "sonido")) {
            // «poné el volumen de la tele en 20», «subí la tele al 20»: la tele no dice en qué volumen está,
            // así que se baja a cero y se sube hasta ese número.
            Regex("\\b(?:al|en|a) (?:nivel |volumen )?$num\\b").find(t)?.groupValues?.get(1)?.let { numero(it) }?.let { return Orden.Tele("vol_nivel", it.coerceIn(0, 60)) }
            // «subí 5 el volumen», «bajale 3 a la tele»: esa cantidad de toques.
            if (veces == 1) Regex("\\b(?:subi|subile|sube|suba|baja|bajale|bajar|subir|baje) (?:el volumen |el sonido )?$num\\b").find(t)?.groupValues?.get(1)?.let { numero(it) }?.let { veces = it }
        }
        return when {
            tiene("volumen", "sonido") && tiene("baja", "bajar", "bajale", "baje", "menos") -> Orden.Tele("vol_menos", if (veces > 1) veces else 3)
            tiene("volumen", "sonido") || tiene("mas fuerte") -> Orden.Tele("vol_mas", if (veces > 1) veces else 3)
            tiene("mas bajo") -> Orden.Tele("vol_menos", if (veces > 1) veces else 3)
            tiene("silencia", "silencio", "mute", "mutea") -> Orden.Tele("silencio")
            canal && tiene("anterior", "atras", "baja", "bajar", "bajalo", "volve", "abajo", "menos") -> Orden.Tele("canal_menos", veces)
            canal -> Orden.Tele("canal_mas", veces)
            tiene("netflix") -> Orden.Tele("netflix")
            tiene("youtube", "you tube") -> Orden.Tele("youtube")
            tiene("entrada", "fuente", "hdmi", "source") -> Orden.Tele("fuente")
            tiene("apaga", "apagar", "apagala", "apague", "prende", "prender", "prendela", "prenda", "enciende", "encende",
                "encender", "encendela", "encienda") -> Orden.Tele("encender")
            // Moverse por los menús de la tele: «tele arriba», «bajá en la tele», «aceptar en la tele».
            tiene("arriba", "subi", "sube") -> Orden.Tele("arriba", veces)
            tiene("abajo", "baja", "bajá", "bajar") -> Orden.Tele("abajo", veces)
            tiene("izquierda") -> Orden.Tele("izquierda", veces)
            tiene("derecha") -> Orden.Tele("derecha", veces)
            tiene("ok", "okey", "aceptar", "acepta", "elegi", "elegir", "entra", "selecciona", "dale play") -> Orden.Tele("ok")
            tiene("atras", "volve", "volver") -> Orden.Tele("atras")
            tiene("inicio", "menu", "home", "principal") -> Orden.Tele("inicio")
            else -> null
        }
    }

    /** «volvé al inicio», «abrí tu menú», «cerrá Spotify», «cerrá todo». */
    private fun inicioYCerrar(t: String): Orden? {
        val s = t.removePrefix("jarvis ").trim()
        if (Regex("^(?:volve|volver|anda|ir|ve|vamos|llevame|pasa|anda|tira|manda(?:me)?)(?: a| al| para)?(?: la)? (?:al )?(?:inicio|pantalla (?:de )?inicio|pantalla principal|escritorio|home|menu principal del (?:telefono|celular))$").matches(s)
            || s in setOf("inicio", "al inicio", "pantalla de inicio", "home", "sali", "sali de aca", "salir", "minimiza", "minimiza todo"))
            return Orden.Inicio(false)
        if (Regex("^(?:volve|volver|anda|ir|abri|abrir|mostrame|pasa)(?: a| al)? (?:tu|el|la) (?:menu|app|aplicacion|pantalla)(?: de jarvis)?$").matches(s)
            || Regex("^(?:volve|volver|anda|ir|abri|mostrame)(?: a| al)? ?(?:su |tu )?menu(?: de jarvis)?$").matches(s)
            || s in setOf("abri jarvis", "menu de jarvis", "tu menu", "abrite", "mostrate")) return Orden.Inicio(true)
        if (Regex("^(?:cerra|cierra|cerrar|cerrame|mata|matá|liquida)(?: todo| todas(?: las)? (?:apps|aplicaciones)| las (?:apps|aplicaciones)(?: abiertas)?| todas)$").matches(s)) return Orden.CerrarApp(null)
        if (Regex("^(?:cerra|cierra|cerrar|cerrame|sali de)(?: esto| esta (?:app|aplicacion)| la (?:app|aplicacion)| eso)$").matches(s)) return Orden.CerrarApp("")
        Regex("^(?:cerra|cierra|cerrar|cerrame|mata|sali de|salir de)(?: la (?:app|aplicacion)(?: de)?| el| la)? (.{2,30})$").find(s)?.let { m ->
            val n = m.groupValues[1].trim()
            if (Regex("\\b(?:puerta|ventana|sesion|conexion|compu|computadora|pc|gestos?|modo)\\b").containsMatchIn(n)) return null
            return Orden.CerrarApp(n)
        }
        return null
    }

    /** Música: siguiente, anterior, pausa, seguir; y «poné/reproducí X (en Spotify/YouTube)». */
    private fun musica(t: String): Orden? {
        fun tiene(vararg p: String) = p.any { Regex("\\b$it\\b").containsMatchIn(t) }
        if (tiene("siguiente cancion", "siguiente tema", "proxima cancion", "proximo tema", "otra cancion", "otro tema",
                "cambia de musica", "cambia la musica", "cambia de cancion", "cambia la cancion", "cambia el tema", "cambiala",
                "pasa la cancion", "pasa el tema", "pasala", "saltea", "salta la cancion", "salta el tema", "adelanta la cancion", "adelanta el tema")
            || t in setOf("siguiente", "la siguiente", "otra", "adelanta", "jarvis siguiente", "proxima"))
            return Orden.MusicaTecla("siguiente")
        if (tiene("cancion anterior", "tema anterior", "la anterior", "volve a la anterior", "pone la anterior", "volve a poner la anterior"))
            return Orden.MusicaTecla("anterior")
        if (tiene("pausa", "pausala", "pausar", "pausa la musica", "para la musica", "para la cancion", "detene la musica",
                "frena la musica", "apaga la musica", "corta la musica", "quita la musica"))
            return Orden.MusicaTecla("pausa")
        if (tiene("reanuda", "reanudar", "segui con la musica", "continua la musica", "segui la musica", "dale play", "pone play", "play")
            || t in setOf("pone musica", "pone la musica", "pone un poco de musica", "pone algo de musica", "quiero escuchar musica", "musica"))
            return Orden.MusicaTecla("seguir")
        val m = Regex("^(?:jarvis )?(?:pone(?:me|nos)?|poneme|reproduci|reproduce|reproducime|toca|tocame|quiero escuchar|quiero oir|hace sonar|busca(?:me)?)" +
            "(?: (?:la cancion|el tema|la musica|musica|algo|un poco|la lista|el disco|el album|canciones))?(?: de)? (.+?)" +
            "(?: (?:en|por|desde) (spotify|youtube music|youtube|you tube|yutub))?$").find(t) ?: return null
        val busqueda = m.groupValues[1].trim()
        val app = m.groupValues[2].ifEmpty { null }
        val verbo = t.removePrefix("jarvis ").substringBefore(" ")
        if (verbo.startsWith("busca") && app == null) return null
        if (busqueda.length < 2 || busqueda in setOf("musica", "la musica", "algo", "un poco de musica")) return Orden.MusicaTecla("seguir")
        return Orden.MusicaBuscar(busqueda, app)
    }

    /** «anotá pan y leche», «agregá café a la lista», «¿qué hay en la lista?», «ya compré el pan», «borrá la lista». */
    private fun lista(original: String, t: String): Orden? {
        val enLista = Regex("\\blista\\b").containsMatchIn(t)
        if (enLista && Regex("\\b(que hay|que tengo|lee|leeme|decime|dime|repasa|como esta|que dice|que falta)\\b").containsMatchIn(t)) return Orden.ListaLeer
        if (Regex("\\bque (tengo|hay|falta) (que|para) comprar\\b").containsMatchIn(t)) return Orden.ListaLeer
        if (Regex("^(?:jarvis )?(?:borra|vacia|limpia|elimina) (?:toda )?la lista(?: de (?:compras|las compras|supermercado))?(?: entera| completa)?$").containsMatchIn(t)
            || Regex("\\bya compre todo\\b").containsMatchIn(t)) return Orden.ListaVaciar
        Regex("^(?:jarvis )?(?:ya compre|ya tengo) (.+)$").find(t)?.let { return Orden.ListaQuitar(it.groupValues[1].trim()) }
        if (enLista) Regex("^(?:jarvis )?(?:saca|quita|borra|elimina|tacha) (.+?) de la lista").find(t)?.let { return Orden.ListaQuitar(it.groupValues[1].trim()) }
        // Agregar: se usa el texto original (conserva mayúsculas y tildes de lo anotado).
        val o = original.trim().replace(Regex("^[¿¡]+"), "").trimEnd('.', '!', '?')
        val conLista = Regex("^(?:jarvis,?\\s+)?(?:agreg[aá]|sum[aá]|anot[aá]|pon[eé]|met[eé]|añad[ií]|anade|incluí|inclu[ií])(?:me)?\\s+(.+?)\\s+(?:a|en)\\s+la\\s+lista(?:\\s+de(?:\\s+las)?\\s+(?:compras|supermercado|súper|super))?$", RegexOption.IGNORE_CASE).find(o)
        val sinLista = Regex("^(?:jarvis,?\\s+)?(?:anot[aá](?:me)?|agreg[aá](?:me)?|hay que comprar|tengo que comprar|necesito comprar|falta comprar|se acab[oó] el|se acab[oó] la|se acabaron las|se acabaron los|se terminó el|se terminó la)\\s+(.+)$", RegexOption.IGNORE_CASE).find(o)
        val cosas = (conLista ?: sinLista)?.groupValues?.get(1)?.trim() ?: return null
        // «anotá que…» es para la memoria, no para la lista.
        if (conLista == null && Regex("^(?:que|de que)\\b", RegexOption.IGNORE_CASE).containsMatchIn(cosas)) return null
        if (conLista == null && normalizar(o).startsWith("agrega") && !Regex("\\b(comprar|compras)\\b").containsMatchIn(t) && !enLista) return null
        val items = cosas.split(Regex(",|\\s+y\\s+")).map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
        return if (items.isEmpty()) null else Orden.ListaAgregar(items)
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

    /**
     * «recordame en 20 minutos sacar la ropa», «recordame mañana a las 9 llamar al médico»,
     * «avisame a las 18 que compre pan». Sin texto («avisame en 5 minutos») es un temporizador.
     */
    private fun recordatorio(original: String, t: String): Orden? {
        val o = original.trim().replace(Regex("^[¿¡]+"), "").trimEnd('.', '!', '?')
        val m = Regex("^(?:jarvis,?\\s+)?(?:record[aá]me(?:lo)?|ac[uo]?[eé]?rd[aá]me|av[ií]s[aá]me|recu[eé]rdame)\\s+(.+)$", RegexOption.IGNORE_CASE).find(o)
            ?: return null
        val resto = m.groupValues[1]
        val tr = normalizar(resto)
        val manana = Regex("\\bmanana\\b").findAll(tr).any { r -> !tr.substring(0, r.range.first).endsWith("de la ") }
        val ahora = System.currentTimeMillis()
        val cuando: Long? = duracion(tr)?.let { ahora + it * 1000L } ?: horaDe(tr)?.let { (h0, mi) ->
            var h = h0
            val c = java.util.Calendar.getInstance()
            val ahoraH = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
            val especifico = Regex("\\bde la (manana|tarde|noche|madrugada)\\b|\\bpm\\b|\\bam\\b").containsMatchIn(tr)
            // «a las 6» dicho a las 11 de la mañana: seguramente son las 18.
            if (!manana && !especifico && h in 1..11 && h * 60 + mi <= ahoraH && (h + 12) * 60 + mi > ahoraH) h += 12
            c.set(java.util.Calendar.HOUR_OF_DAY, h); c.set(java.util.Calendar.MINUTE, mi)
            c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0)
            if (manana) c.add(java.util.Calendar.DAY_OF_YEAR, 1)
            else if (c.timeInMillis <= ahora) c.add(java.util.Calendar.DAY_OF_YEAR, 1)
            c.timeInMillis
        }
        val pal = "[a-záéíóúñ]+"
        var txt = resto
            .replace(Regex("(?:dentro de|en)\\s+(?:media hora|(?:\\d+|$pal)(?:\\s+y\\s+(?:medio|media|cinco))?\\s+(?:horas?|minutos?|min|segundos?|seg)(?:\\s+y\\s+(?:medio|media|(?:\\d+|$pal)\\s+(?:minutos?|segundos?)))?)", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("(?:(?:hoy|ma[nñ]ana)\\s+)?(?:a|para)\\s+las?\\s+(?:\\d{1,2}(?::\\d{2})?|$pal)(?:\\s+y\\s+(?:media|cuarto|\\d{1,2}|$pal))?(?:\\s+de\\s+la\\s+(?:ma[nñ]ana|tarde|noche|madrugada))?", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b(?:hoy|ma[nñ]ana)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ").trim().trim(',', '.', ' ')
        while (true) {
            val nuevo = txt.replace(Regex("^(?:que|de|a|lo de|el|por favor)\\s+", RegexOption.IGNORE_CASE), "").trim()
            if (nuevo == txt) break
            txt = nuevo
        }
        if (cuando == null) return if (txt.isNotEmpty()) Orden.Charla("¿Para cuándo se lo recuerdo, señor? Dígamelo todo junto; por ejemplo: recordame en veinte minutos sacar la ropa.") else null
        if (txt.isEmpty() || normalizar(txt) in setOf("algo", "esto", "eso")) {
            val seg = ((cuando - ahora) / 1000).toInt()
            return if (duracion(tr) != null && seg in 1..86_400) Orden.Temporizador(seg) else Orden.Recordatorio(cuando, "Su recordatorio")
        }
        return Orden.Recordatorio(cuando, txt.replaceFirstChar { it.uppercase() })
    }

    /** «recordá que…», «¿qué recordás de mí?», «olvidá que…», «olvidá todo». */
    private fun memoria(original: String, t: String): Orden? {
        val o = original.trim().replace(Regex("^[¿¡]+"), "")
        Regex("^(?:jarvis,? )?(?:record[aá]|recuerd[ae]|acord[aá]te|acu[eé]rdate|anot[aá]|anote|guard[aá]|guarde|memoriz[aá])(?: que| de que)? (.+)$",
            RegexOption.IGNORE_CASE).find(o)?.let { m ->
            val dato = m.groupValues[1].trim()
            if (normalizar(dato).split(" ").size >= 2) return Orden.Recordar(dato)
        }
        Regex("^(?:jarvis,? )?(?:ten[eé] en cuenta|tenga en cuenta|ten en cuenta|te cuento|le cuento|para que sepas|para que sepa|sab[eé]s qu[eé]|quiero que sepas|no te olvides|no se olvide) (?:de )?que (.+)$",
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
    internal fun duracion(t: String): Int? {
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
        if (Regex("\\b(hora|horas) y media\\b").containsMatchIn(t)) total += 1800
        return if (hubo && total in 1..(24 * 3600)) total else null
    }

    /** «a las 7», «a las 7 y media», «a las 7:30», «a las 6 y cuarto de la tarde», «a las 19». */
    internal fun horaDe(t: String): Pair<Int, Int>? {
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
