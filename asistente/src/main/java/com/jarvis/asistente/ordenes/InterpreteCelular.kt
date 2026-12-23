package com.jarvis.asistente.ordenes

import java.util.Calendar

/** Reglas fijas de las órdenes del celular. Todas exigen la frase entera, para no pisar las reglas que ya funcionaban. */
object InterpreteCelular {
    private const val DOC = "(?:documento|archivo|escrito|texto|hoja|word)(?: (?:de|en) word)?"
    private const val ABRIR = "(?:abri|abre|abrir|abrime|abreme|abra)"
    private val I = RegexOption.IGNORE_CASE

    /** [t] = frase normalizada; [original] conserva mayúsculas y tildes. */
    fun interpretar(original: String, t0: String): Orden? {
        val t = t0.removePrefix("jarvis ").removeSuffix(" jarvis").removeSuffix(" por favor").trim()
        val o = original.trim().replace(Regex("^[¿¡]+"), "").replace(Regex("^jarvis[,.]?\\s+", I), "").trimEnd('.', '!', '?')
            .replace(Regex("[,]?\\s+(?:por favor|jarvis)$", I), "").trim()
        return documentos(o, t) ?: rutinas(o, t) ?: llamadas(t) ?: grabaciones(t) ?: pantalla(t) ?: redes(o, t) ?: ajustes(t) ?: agenda(o, t) ?: mapas(o, t)
    }

    private fun Regex.en(s: String) = matchEntire(s)

    private fun documentos(o: String, t: String): Orden? {
        Regex("(?:$ABRI_CREA) (?:un |una |otro |otra )(?:nuevo |nueva )?$DOC(?: (?:nuevo|nueva|en blanco))?(?: (?:llamado|llamada|que se llame|con el titulo|titulado) (.+))?").en(t)?.let { m ->
            val titulo = m.groupValues[1].ifEmpty { null }?.let { cola(o, it) }
            return OrdenCelular.Dictar(titulo)
        }
        // «necesito escribir una carta para mi jefe»: el nombre del archivo sale de ahí.
        Regex("(?:(?:necesito|quiero|vamos a|ayudame a|tengo que) (?:escribir|redactar|dictar(?:te)?|hacer)|escribi|escribime|redacta|redactame|hace|haceme) una? ((?:$ESCRITOS)(?: .+)?)").en(t)?.let {
            return OrdenCelular.Dictar(cola(o, it.groupValues[1]).replaceFirstChar { c -> c.uppercase() }) }
        if (Regex("(?:documento nuevo|nuevo documento|quiero (?:dictar|dictarte|escribir)(?: (?:algo|un texto|una carta|un documento|en word))?|(?:te voy a|voy a) dictar(?:te)?(?: algo| un documento)?|" +
                "toma dictado|escribi lo que (?:te )?(?:digo|dicto)|$ABRIR (?:el )?word y (?:escribi|te dicto|quiero escribir).*)").matches(t)) return OrdenCelular.Dictar(null)
        Regex("(?:segui|seguir|sigue|continua|continuar|sigamos|retoma|agrega(?:le)?(?: algo)?)(?: (?:con|a|escribiendo|en))* (?:el|al|mi|ese) (?:ultimo )?$DOC(?: (?:de ayer|de hoy|de antes|anterior))?(?: (?:de|sobre|llamado) (.+))?").en(t)?.let {
            return OrdenCelular.SeguirDocumento(it.groupValues[1].ifEmpty { null }) }
        Regex("(?:$ABRIR|mostrame|muestrame) (?:el|mi) (?:ultimo )?(?:documento|escrito)(?: (?:de ayer|de hoy|anterior))?(?: (?:(?:de|sobre|llamado|que se llama) )?(.+))?").en(t)?.let {
            return OrdenCelular.AbrirDocumento(it.groupValues[1].ifEmpty { null }) }
        if (Regex("(?:que|cuales|cuantos) (?:son mis )?documentos(?: (?:tengo|hay|hice|guarde))*|mis documentos").matches(t)) return OrdenCelular.ListarDocumentos
        return null
    }
    private const val ESCRITOS = "carta|informe|ensayo|monografia|cuento|solicitud|trabajo practico|curriculum|discurso|poema|contrato|presupuesto|acta"
    private const val ABRI_CREA = "abri|abre|abrir|abrime|abreme|abra|crea|creame|crear|empeza|empezar|empecemos|hace|haceme|hagamos|arma|armame|escribi|escribime|escribamos|necesito|quiero escribir|quiero hacer|vamos a escribir"

    private fun rutinas(o: String, t: String): Orden? {
        if (Regex("(?:que|cuales son mis|decime mis|lista de|mis) rutinas(?: (?:tengo|hay|sabes))?").matches(t)) return OrdenCelular.ListarRutinas
        Regex("(?:borra|elimina|quita|saca|olvida) (?:la |mi )?rutina (?:llamada |de |para )?(.+)").en(t)?.let { return OrdenCelular.BorrarRutina(it.groupValues[1]) }
        Regex("(?:(?:crea|creame|crear|arma|armame|guarda|quiero crear|agrega) (?:una |la )?(?:nueva )?rutina|(?:hace|haceme|quiero|necesito) una (?:nueva )?rutina|nueva rutina)(?: (?:llamada|que se llame|de|para))? (.+)").en(t)?.let {
            return OrdenCelular.CrearRutina(cola(o, it.groupValues[1])) }
        Regex("(?:(?:hace|haceme|ejecuta|activa|empeza|corre|inicia|pone|quiero) )?(?:la |mi )?rutina (?:llamada |de |para )?(.+)").en(t)?.let { return OrdenCelular.HacerRutina(it.groupValues[1]) }
        return null
    }

    private fun llamadas(t: String): Orden? {
        if (Regex("(?:atende|atiende|atendela|atendelo|atender|contesta|contestale|contestar)(?: (?:la llamada|el telefono|el celular|la))?").matches(t)) return OrdenCelular.Atender
        if (Regex("(?:corta|cortale|cortar|colga|colgar|rechaza|rechazala|rechazar|no atiendas)(?: (?:la llamada|el telefono|la))?").matches(t)) return OrdenCelular.Cortar
        Regex("(?:llama|llamar|llamale|llamalo|llamala|marca|marcale|comunicame con)(?: (?:a|al|con))? (.+?) (?:con|en|por|y pone) (?:el )?(?:altavoz|alta voz|parlante|manos libres)").en(t)?.let {
            return Orden.Llamar(it.groupValues[1], altavoz = true) }
        return null
    }

    private fun grabaciones(t: String): Orden? {
        if (Regex("(?:para|parar|corta|termina|terminar|detene|deten|frena|guarda|apaga) (?:la grabacion|de grabar|el audio que grabas)|deja de grabar|listo la grabacion").matches(t)) return OrdenCelular.GrabarAudio(false)
        Regex("(?:(?:graba|grabame|grabar|hace|haceme|saca) (?:un |este )?video|filma(?:me)?(?: (?:esto|un video))?)(.*)").en(t)?.let { m ->
            val resto = m.groupValues[1].trim()
            val selfie = Regex("selfie|de adelante|frontal|delantera").containsMatchIn(resto) || t.startsWith("filmame") || t.startsWith("grabame")
            // «…un video de mi hermano»: igual se graba; lo que sobra no cambia nada.
            return OrdenCelular.Video(Interprete.duracion(resto), selfie)
        }
        if (Regex("(?:graba|grabame|grabar|empeza a grabar|pone a grabar)(?: (?:un |una |el |la |este |esta )?(?:audio|sonido|voz|nota de voz|reunion|clase|charla|conversacion|entrevista|lo que (?:digo|hablo|se dice)))?").matches(t)) return OrdenCelular.GrabarAudio(true)
        return null
    }

    private const val ESTO = "(?:(?:lo que (?:hay|dice|esta|estoy viendo)(?: (?:en )?(?:la )?pantalla)?|(?:en )?(?:la|esta|mi) pantalla|esto|aca|aqui|est[ea] (?:pagina|articulo|nota|mensaje|texto|noticia|mail|correo|publicacion|conversacion|chat)|(?:la|el) (?:pagina|articulo|noticia|conversacion|chat)))"

    private fun pantalla(t: String): Orden? {
        if (Regex("(?:lee|leeme|leer|decime que dice|que dice|que hay)(?: en)? $ESTO(?: en voz alta)?").matches(t)) return OrdenCelular.Pantalla("leer")
        if (Regex("(?:resumi|resumime|resume|resumeme|haceme un resumen de|hace un resumen de|de que (?:se )?trata|explicame) $ESTO").matches(t)) return OrdenCelular.Pantalla("resumir")
        Regex("(?:traduci|traducime|traduce|traduceme) $ESTO(?: (?:al|en) ([a-z]+))?").en(t)?.let { return OrdenCelular.Pantalla("traducir", it.groupValues[1].ifEmpty { "español" }) }
        Regex("(?:mira|fijate(?: en)?|segun) (?:lo que hay en )?(?:la |mi |esta )?pantalla (?:y )?(?:decime |contestame )?(.{4,})").en(t)?.let { return OrdenCelular.Pantalla("preguntar", it.groupValues[1]) }
        return null
    }

    private fun redes(o: String, t: String): Orden? {
        val red = "(${Red.DICHAS})"
        Regex("(?:busca|buscame|abri|abrime|entra|mostrame|quiero ver)(?: (?:a|en))?(?: el| la| al)? (?:perfil|cuenta|usuario|pagina|canal) de (.+?) (?:en|de) $red").en(t)?.let { m ->
            val r = Red.de(m.groupValues[2]) ?: return null
            return OrdenCelular.RedPerfil(r, m.groupValues[1])
        }
        Regex("(?:busca|buscame|buscar) (?:a )?(.+?) en $red").en(t)?.let { m ->
            val r = Red.de(m.groupValues[2]) ?: return null
            // YouTube ya lo resolvía la música («buscá X en YouTube»).
            return if (r == Red.YOUTUBE) null else OrdenCelular.RedBuscar(r, cola(o, m.groupValues[1], final = false))
        }
        val donde = "(?:en|a) (?:mi |la |mis |el )?(?:(?:historia|historias|story|estado|muro|perfil|feed) (?:de|en) )?$red"
        Regex("(?:publica|publicame|subi|subir|subime|comparti|posteala?|postea) (?:la |esta |esa |una |mi )?(?:ultima )?(captura(?: de pantalla)?|foto|selfie|imagen)(?: que (?:saque|tome|hice))? $donde").en(t)?.let { m ->
            val r = Red.de(m.groupValues[2]) ?: return null
            return OrdenCelular.PublicarImagen(r, m.groupValues[1].startsWith("captura"))
        }
        Regex("(?:publica|publicar|postea|escribi|pone) en $red (?:que |esto |lo siguiente )?(.+)").en(t)?.let { m ->
            val r = Red.de(m.groupValues[1]) ?: return null
            return OrdenCelular.PublicarTexto(r, cola(o, m.groupValues[2]).replaceFirstChar { it.uppercase() })
        }
        Regex("(?:tuitea|twittea|tuite) (?:que )?(.+)").en(t)?.let { return OrdenCelular.PublicarTexto(Red.X, cola(o, it.groupValues[1]).replaceFirstChar { c -> c.uppercase() }) }
        return null
    }

    private fun ajustes(t: String): Orden? {
        if (Regex("\\bbrillo\\b").containsMatchIn(t) && Regex("^(?:subi|sube|subir|subile|aumenta|baja|bajar|bajale|bajame|subime|pone|poneme|activa|desactiva|deja|mas|menos|brillo|quita|saca)\\b").containsMatchIn(t) &&
            !Regex("\\b(?:tele|televisor|television|tv)\\b").containsMatchIn(t)) {
            if (Regex("\\bautomatico\\b").containsMatchIn(t)) return OrdenCelular.Brillo(auto = !Regex("^(?:desactiva|quita|saca)").containsMatchIn(t))
            if (Regex("\\b(?:maximo|todo|tope)\\b").containsMatchIn(t)) return OrdenCelular.Brillo(nivel = if (Regex("\\bbaja").containsMatchIn(t)) 0 else 100)
            if (Regex("\\bminimo\\b").containsMatchIn(t)) return OrdenCelular.Brillo(nivel = 0)
            if (Regex("\\b(?:la mitad|medio)\\b").containsMatchIn(t)) return OrdenCelular.Brillo(nivel = 50)
            Regex("\\b(?:al|a|en) ([a-z0-9]+)").find(t)?.let { m -> Interprete.numero(m.groupValues[1])?.let { return OrdenCelular.Brillo(nivel = it.coerceIn(0, 100)) } }
            return OrdenCelular.Brillo(delta = if (Regex("\\b(?:baja|bajar|bajale|bajame|menos)\\b").containsMatchIn(t)) -1 else 1)
        }
        Regex("(activa|prende|desbloquea|desactiva|apaga|bloquea|quita|saca) (?:el giro|la rotacion|el giro automatico|la rotacion automatica|la rotacion de (?:la )?pantalla|el giro de (?:la )?pantalla)").en(t)?.let {
            return OrdenCelular.Giro(it.groupValues[1] in setOf("activa", "prende", "desbloquea")) }
        if (Regex("^(?:que la |deja la |pone la |mantene la )?pantalla .*\\b(?:prendida|encendida|apague|dure|tarde)\\b").containsMatchIn(t)) Interprete.duracion(t)?.let { return OrdenCelular.TiempoPantalla(it) }
        Regex("(?:prende|prendeme|encende|enciende|apaga|apagame|activa|activame|desactiva|abri|conecta|desconecta|cambia|quita|saca|pone)(?: (?:el|la|los|las))? (.+)").en(t)?.let { m ->
            panel(m.groupValues[1])?.let { return OrdenCelular.Interruptor(it) } }
        val aparato = "(?:el |mi )?(?:telefono|celular)"
        if (Regex("(?:pone(?:lo|te)?|deja(?:lo)?|pasa(?:lo)?)(?: $aparato)? (?:en|a) (?:modo )?(?:vibrar|vibracion|vibrador)|modo vibra(?:r|cion|dor)|activa (?:la vibracion|el vibrador)").matches(t)) return OrdenCelular.Timbre("vibrar")
        if (Regex("(?:pone|deja|pasa)(?: $aparato) (?:en|a) (?:modo )?silencio|silencia $aparato").matches(t)) return OrdenCelular.Timbre("silencio")
        if (Regex("(?:pone|deja|pasa)(?:le)?(?: a)?(?: $aparato)? (?:con|en) (?:modo )?(?:sonido|timbre)|(?:activa|prende) el (?:timbre|sonido del (?:telefono|celular))|saca(?:le)? (?:el silencio|la vibracion|el vibrador)(?: (?:al|del) (?:telefono|celular))?").matches(t)) return OrdenCelular.Timbre("sonido")
        return null
    }

    private fun panel(s: String): Panel? = when {
        Regex("wi.?fi|internet").matches(s) -> Panel.WIFI
        Regex("blue ?tooth|blutu").matches(s) -> Panel.BLUETOOTH
        Regex("datos(?: moviles)?|internet movil").matches(s) -> Panel.DATOS
        s == "modo avion" -> Panel.AVION
        s == "nfc" -> Panel.NFC
        Regex("ubicacion|gps|localizacion").matches(s) -> Panel.UBICACION
        Regex("punto de acceso|hotspot|zona wi.?fi|compartir internet").matches(s) -> Panel.COMPARTIR
        Regex("ahorro de (?:bateria|energia)").matches(s) -> Panel.AHORRO
        else -> null
    }

    private val DIAS = "domingo|lunes|martes|miercoles|jueves|viernes|sabado"
    private val MESES = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")

    /** Días desde hoy: «hoy», «mañana», «el viernes», «el 5 de enero», «el 15». null = no dijo ningún día. */
    fun dia(t: String, hoy: Calendar = Calendar.getInstance()): Int? {
        fun tiene(p: String) = Regex("\\b(?:$p)\\b").containsMatchIn(t)
        if (tiene("pasado manana")) return 2
        Regex("\\b(?:el |del )?(?:dia )?(\\d{1,2}|primero)(?: de (${MESES.joinToString("|")}|setiembre))\\b|\\b(?:el|del) (?:dia )?(\\d{1,2})\\b").find(t)?.let { m ->
            val d = (m.groupValues[1].ifEmpty { m.groupValues[3] }).let { if (it == "primero") 1 else it.toInt() }
            val c = (hoy.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
            val base = (c.clone() as Calendar)
            val mes = m.groupValues[2].replace("setiembre", "septiembre")
            if (d !in 1..31) return null
            c.set(Calendar.DAY_OF_MONTH, 1)
            if (mes.isNotEmpty()) c.set(Calendar.MONTH, MESES.indexOf(mes))
            fun vale() = d <= c.getActualMaximum(Calendar.DAY_OF_MONTH)
            fun conDia() = (c.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, d) }
            var vueltas = 0
            while ((!vale() || conDia().timeInMillis < base.timeInMillis - 3_600_000L) && vueltas++ < 14) c.add(if (mes.isNotEmpty()) Calendar.YEAR else Calendar.MONTH, 1)
            return Math.round((conDia().timeInMillis - base.timeInMillis) / 86_400_000.0).toInt()
        }
        Regex("\\b($DIAS)\\b").find(t)?.let { m ->
            val n = DIAS.split("|").indexOf(m.groupValues[1])
            return (n - (hoy.get(Calendar.DAY_OF_WEEK) - 1) + 7) % 7
        }
        if (Regex("\\bmanana\\b").findAll(t).any { r -> !Regex("(?:de|por|a) la $").containsMatchIn(t.substring(0, r.range.first)) && !t.substring(0, r.range.first).endsWith("esta ") }) return 1
        if (tiene("hoy|esta (?:tarde|noche|manana)")) return 0
        return null
    }

    private fun agenda(o: String, t: String): Orden? {
        val cuando = "(?:(?:para )?(?:hoy|manana|pasado manana|(?:el )?(?:$DIAS)|el (?:dia )?\\d{1,2}(?: de [a-z]+)?))"
        if (Regex("(?:que (?:tengo|hay)|tengo algo|que citas tengo|que eventos tengo|como viene)(?: (?:agendado|anotado|en (?:la|mi) agenda|en (?:el|mi) calendario))?(?: $cuando)?(?: en (?:la|mi|el) (?:agenda|calendario))?").matches(t) &&
            (Regex("agenda|calendario|citas|eventos|tengo algo").containsMatchIn(t) || dia(t) != null)) return OrdenCelular.LeerAgenda(dia(t) ?: 0)
        if (Regex("(?:lee|leeme|decime|mostrame|como viene)? ?(?:mi|la) (?:agenda|calendario)(?: (?:de|del|para))?(?: $cuando)?").matches(t)) return OrdenCelular.LeerAgenda(dia(t) ?: 0)
        val m = Regex("(?:agend[aá](?:me)?|(?:anot[aá](?:me)?|pon[eé](?:me)?|agreg[aá](?:me)?|cre[aá](?:me)?)\\s+(?:(?:en|a)\\s+(?:la|mi)\\s+agenda|(?:en\\s+el|al|en\\s+mi)\\s+calendario|un\\s+evento|una\\s+cita))[,:]?\\s+(.+)", I).matchEntire(o) ?: return null
        val resto = m.groupValues[1]
        val tr = Interprete.normalizar(resto)
        val titulo = tituloCita(resto)
        val hora = Interprete.horaDe(tr) ?: return Orden.Charla("¿A qué hora, señor? Dígamelo todo junto; por ejemplo: agendá turno con el dentista el viernes a las diez.")
        if (titulo.isEmpty()) return Orden.Charla("¿Qué le agendo, señor? Dígamelo todo junto; por ejemplo: agendá turno con el dentista el viernes a las diez.")
        var h = hora.first
        // «a las 5» sin aclarar: una cita a las 5 de la madrugada es rara; se entiende la tarde y JARVIS repite la hora.
        if (h in 1..7 && !Regex("\\bde la (?:manana|madrugada)\\b|\\bam\\b").containsMatchIn(tr)) h += 12
        val c = Calendar.getInstance()
        val d = dia(tr)
        c.add(Calendar.DAY_OF_YEAR, d ?: 0)
        c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, hora.second); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= System.currentTimeMillis()) {
            if (d == null) c.add(Calendar.DAY_OF_YEAR, 1)
            else if (Regex("\\b(?:$DIAS)\\b").containsMatchIn(tr)) c.add(Calendar.DAY_OF_YEAR, 7)
        }
        return OrdenCelular.CrearCita(c.timeInMillis, titulo)
    }

    /** Quita el día y la hora y deja el motivo de la cita. */
    private fun tituloCita(s: String): String {
        val mes = MESES.joinToString("|") + "|setiembre"
        var r = " $s "
            .replace(Regex("\\b(?:a|para) las? (?:\\d{1,2}(?::\\d{2})?|[a-záéíóú]+)(?:\\s+y\\s+(?:media|cuarto|\\d{1,2}|veinte|diez|cinco|veinticinco|cuarenta|cincuenta))?(?:\\s+(?:de|por) la (?:ma[nñ]ana|tarde|noche|madrugada))?(?:\\s+(?:am|pm|a\\. ?m\\.?|p\\. ?m\\.?))?(?:\\s+en punto)?", I), " ")
            .replace(Regex("\\b(?:para |el |del )?(?:d[ií]a )?(?:\\d{1,2}|primero) de (?:$mes)(?: de \\d{4})?", I), " ")
            .replace(Regex("\\b(?:para )?el (?:d[ií]a )?\\d{1,2}(?=\\s|$)", I), " ")
            .replace(Regex("\\b(?:para |este |el pr[oó]ximo |pr[oó]ximo )?(?:el |del )?(?:domingo|lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado)(?: que viene| pr[oó]ximo)?(?=\\s|,|$)", I), " ")
            .replace(Regex("\\b(?:para )?(?:pasado ma[nñ]ana|ma[nñ]ana|hoy|esta tarde|esta noche)(?=\\s|,|$)", I), " ")
            .replace(Regex("\\s+"), " ").trim(' ', ',', '.')
        r = r.replace(Regex("^(?:que tengo|tengo|que|un evento|una cita|para)\\s+", I), "").replace(Regex("\\s+(?:para|el|a|de)$", I), "").trim(' ', ',', '.')
        return r.replaceFirstChar { it.uppercase() }
    }

    private fun mapas(o: String, t: String): Orden? {
        Regex("(?:llevame|guiame|navega|navegar|como llego|como hago para llegar|como voy|indicame como (?:ir|llegar)|quiero ir|necesito ir) (?:a|al|hasta|para) (.+)").en(t)?.let {
            return OrdenCelular.Navegar(cola(o, it.groupValues[1])) }
        Regex("(?:busca|buscame|mostrame|donde hay|hay|encontrame)(?: (?:un|una|el|la|algun|alguna))? (.+?) (?:cerca(?: de (?:aca|aqui|mi|casa))?|por aca|por la zona|en el mapa|en maps|en google maps)(?: abiert[oa])?").en(t)?.let {
            return OrdenCelular.MapaBuscar(it.groupValues[1]) }
        return null
    }

    /**
     * Recupera del texto original (con mayúsculas y tildes) la parte que la regla encontró en el normalizado.
     * Se cuenta en palabras, porque normalizar no cambia cuántas hay. [final] = la parte llega hasta el final.
     */
    private fun cola(o: String, parte: String, final: Boolean = true): String {
        val palabras = o.split(Regex("\\s+")).filter { Interprete.normalizar(it).isNotEmpty() }
        val n = parte.split(" ").size
        if (n > palabras.size) return parte
        if (final) return palabras.takeLast(n).joinToString(" ").trim()
        for (i in 0..palabras.size - n) {
            val v = palabras.subList(i, i + n).joinToString(" ")
            if (Interprete.normalizar(v) == parte) return v.trim(' ', ',', '.', '?', '!')
        }
        return parte
    }
}
