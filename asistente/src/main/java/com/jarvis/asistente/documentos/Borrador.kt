package com.jarvis.asistente.documentos

import com.jarvis.asistente.ordenes.Interprete

/** Lo que pide cada frase dicha durante el dictado. */
sealed class Paso {
    /** La frase quedó escrita (o se aplicó un formato): JARVIS no dice nada y sigue escuchando. */
    object Escrito : Paso()
    class Decir(val texto: String) : Paso()
    class LeerTexto(val texto: String) : Paso()
    object Corregir : Paso()
    object Guardar : Paso()
    object Descartar : Paso()
}

/**
 * El texto que se va dictando. Sin nada de Android, para poder probarlo solo.
 * Cada frase guarda una copia del estado anterior: «borrá lo último» la recupera.
 */
class Borrador(inicial: List<Parrafo> = emptyList(), var nombre: String? = null) {
    private var parrafos = inicial.toMutableList()
    private val anteriores = ArrayDeque<Pair<List<Parrafo>, Boolean>>()
    /** La próxima frase empieza un párrafo nuevo. */
    private var parrafoNuevo = inicial.isNotEmpty()
    /** Nivel de título que espera texto («título» dicho solo). */
    private var esperaTitulo = 0

    fun lista(): List<Parrafo> = parrafos.filter { it.texto.isNotBlank() }
    fun texto() = lista().joinToString("\n") { it.texto }
    val vacio get() = lista().isEmpty()

    fun reemplazar(l: List<Parrafo>) { recordar(); parrafos = l.toMutableList(); parrafoNuevo = false }

    private fun recordar() {
        anteriores.addLast(parrafos.toList() to parrafoNuevo)
        if (anteriores.size > 100) anteriores.removeFirst()
    }

    fun procesar(frase: String): Paso {
        val t = Interprete.normalizar(frase).removePrefix("jarvis ").removeSuffix(" jarvis").removeSuffix(" por favor")
        fun es(p: String) = Regex("^(?:$p)$").matches(t)
        when {
            es("(?:listo|bueno|ya esta|eso es todo|perfecto)?(?: y)? ?(?:guarda(?:lo|r|melo)?|guarde(?:lo)?|guarda el (?:documento|archivo|texto))") ||
                es("listo|ya esta|eso es todo|fin del (?:documento|dictado)|termina(?:r|mos)?(?: el (?:documento|dictado))?|deja de escribir|cerra el documento") -> return Paso.Guardar
            es("(?:cancela|descarta|olvida)(?:lo|r)?(?: (?:el|este) (?:documento|dictado|texto))?|no lo guardes") -> return Paso.Descartar
            es("(?:borra|saca|quita|elimina|tacha)(?:me)? (?:lo ultimo|eso|la ultima (?:frase|parte|oracion)|lo ultimo que dije)|deshace(?:r|lo)?|volve atras|no eso no") -> {
                esperaTitulo = 0
                val antes = anteriores.removeLastOrNull() ?: return Paso.Decir("No hay nada para borrar, señor.")
                parrafos = antes.first.toMutableList(); parrafoNuevo = antes.second
                val ultimo = parrafos.lastOrNull { it.texto.isNotBlank() }?.texto
                return Paso.Decir(if (ultimo == null) "Borrado. La hoja quedó en blanco." else "Borrado. Quedó en: ${finDe(ultimo)}")
            }
            es("(?:borra|elimina)(?:lo)? todo|empeza de nuevo|empecemos de nuevo") -> {
                if (vacio) return Paso.Decir("La hoja ya está en blanco, señor.")
                recordar(); parrafos.clear(); parrafoNuevo = false; esperaTitulo = 0
                return Paso.Decir("Borré todo, señor. Diga deshacer si lo quiere de vuelta.")
            }
            es("(?:lee|leeme|leelo|leemelo)(?: (?:todo|lo que va|lo que llev(?:o|amos|as)(?: escrito)?|lo que hay|lo que escribiste|lo que tengo|el texto|el documento))*|que llevo escrito|como va|como quedo") ->
                return if (vacio) Paso.Decir("Todavía no hay nada escrito, señor.") else Paso.LeerTexto(texto())
            es("(?:lee|leeme) (?:lo ultimo|el ultimo parrafo|la ultima parte)") ->
                return if (vacio) Paso.Decir("Todavía no hay nada escrito, señor.") else Paso.LeerTexto(lista().last().texto)
            es("(?:corregi|corrige|corrija|corregir|revisa|arregla)(?:lo|melo)?(?: (?:el texto|el documento|todo|la ortografia|los errores))?") ->
                return if (vacio) Paso.Decir("Todavía no hay nada escrito, señor.") else Paso.Corregir
            es("(?:punto y aparte|punto aparte|nuevo parrafo|parrafo nuevo|otro parrafo|aparte)") -> { cerrarParrafo(); return Paso.Escrito }
            es("titulo|poneme un titulo|pone un titulo") -> { esperaTitulo = 1; return Paso.Decir("¿Qué título, señor?") }
            es("subtitulo|poneme un subtitulo|pone un subtitulo") -> { esperaTitulo = 2; return Paso.Decir("¿Qué subtítulo, señor?") }
        }
        Regex("^(?:llam[aá]lo|pon[eé]le de nombre|pon[eé]le nombre|gu[aá]rdalo como|guardalo con el nombre)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(limpiar(frase))?.let {
                nombre = it.groupValues[1].trim().trimEnd('.')
                return Paso.Decir("Se llamará $nombre, señor.")
            }
        Regex("^(sub)?t[ií]tulo[:,]?\\s+(.+)$", RegexOption.IGNORE_CASE).find(limpiar(frase))?.let {
            ponerTitulo(it.groupValues[2], if (it.groupValues[1].isEmpty()) 1 else 2); return Paso.Escrito
        }
        if (esperaTitulo > 0) { ponerTitulo(frase, esperaTitulo); esperaTitulo = 0; return Paso.Escrito }
        escribir(frase)
        return Paso.Escrito
    }

    private fun limpiar(f: String) = f.trim().replace(Regex("^jarvis,?\\s+", RegexOption.IGNORE_CASE), "")

    private fun ponerTitulo(t: String, nivel: Int) {
        recordar()
        parrafos += Parrafo(puntuar(t).trim().trimEnd('.', ',').replaceFirstChar { it.uppercase() }, nivel)
        parrafoNuevo = true
    }

    /** «Punto y aparte»: cierra con punto el párrafo si le falta. */
    private fun cerrarParrafo() {
        recordar()
        val u = parrafos.lastOrNull()
        if (u != null && u.nivel == 0 && u.texto.isNotEmpty() && u.texto.last() !in ".!?:;") parrafos[parrafos.size - 1] = u.copy(texto = u.texto.trimEnd(',') + ".")
        parrafoNuevo = true
    }

    private fun escribir(frase: String) {
        recordar()
        // «…punto y aparte…» en medio de la frase parte el párrafo en dos.
        val trozos = frase.trim().split(Regex("[,.]?\\s*\\b(?:punto y aparte|punto aparte|nuevo párrafo|nuevo parrafo)\\b[,.]?\\s*", RegexOption.IGNORE_CASE))
        trozos.forEachIndexed { i, trozo ->
            if (i > 0) {
                val u = parrafos.lastOrNull()
                if (u != null && u.nivel == 0 && u.texto.isNotEmpty() && u.texto.last() !in ".!?:;") parrafos[parrafos.size - 1] = u.copy(texto = u.texto.trimEnd(',') + ".")
                parrafoNuevo = true
            }
            val limpio = puntuar(trozo)
            if (limpio.isNotBlank()) agregar(limpio)
        }
    }

    private fun agregar(limpio: String) {
        val u = parrafos.lastOrNull()
        if (u == null || parrafoNuevo || u.nivel > 0) {
            parrafos += Parrafo(limpio.trimStart(',', '.', ';', ':', ' ').replaceFirstChar { it.uppercase() })
            parrafoNuevo = false
            return
        }
        val pegado = limpio.first() in ",.;:?!)"
        val arranca = u.texto.isEmpty() || u.texto.last() in ".!?"
        // El reconocedor pone mayúscula al empezar cada frase; a mitad de oración solo se respeta en nombres propios (no se puede saber): se deja.
        val sig = if (arranca) limpio.replaceFirstChar { it.uppercase() } else limpio
        parrafos[parrafos.size - 1] = u.copy(texto = u.texto + (if (pegado || u.texto.isEmpty()) "" else " ") + sig)
    }

    companion object {
        private fun finDe(t: String) = t.split(" ").takeLast(6).joinToString(" ")

        /** Convierte la puntuación dictada («coma», «dos puntos», «punto») en signos. */
        fun puntuar(t: String): String {
            val i = RegexOption.IGNORE_CASE
            var s = " " + t.trim() + " "
            s = s.replace(Regex("[,.]?\\s+punto y coma\\b[,.]?", i), ";")
                .replace(Regex("[,.]?\\s+dos puntos\\b[,.:]?", i), ":")
                .replace(Regex("[,.]?\\s+puntos suspensivos\\b[,.]?", i), "…")
                .replace(Regex("[,.]?\\s+punto(?: y)? seguido\\b[,.]?", i), ".")
                .replace(Regex("\\s+(?:abre|abrir) (?:signo de )?(?:pregunta|interrogación|interrogacion)\\s+", i), " ¿")
                .replace(Regex("[,.]?\\s+(?:cierra|cerrar) (?:signo de )?(?:pregunta|interrogación|interrogacion)\\b[,.?]?", i), "?")
                .replace(Regex("\\s+(?:abre|abrir) (?:signo de )?(?:exclamación|exclamacion|admiración|admiracion)\\s+", i), " ¡")
                .replace(Regex("[,.]?\\s+(?:cierra|cerrar) (?:signo de )?(?:exclamación|exclamacion|admiración|admiracion)\\b[,.!]?", i), "!")
                .replace(Regex("\\s+(?:abre|abrir) paréntesis\\s+", i), " (").replace(Regex("\\s+(?:cierra|cerrar) paréntesis\\b", i), ")")
                .replace(Regex("\\s+(?:abre|abrir) comillas\\s+", i), " «").replace(Regex("\\s+(?:cierra|cerrar) comillas\\b", i), "»")
                // «coma» también es verbo («que coma algo»): después de esas palabras se deja.
                .replace(Regex("(?<!\\b(?:que|en|la|una|no|se|lo|le|ni|usted|como|cuando|él))[,.]?\\s+coma\\b[,.]?", i), ",")
                // «punto» solo cuenta como signo al final de lo dicho («punto de vista» queda igual).
                .replace(Regex("(?<!\\b(?:un|el|al|del|este|ese|cada|primer|último|en|qué|algún|ningún|su|mi))[,.]?\\s+punto\\s*[.]?\\s*$", i), ".")
            // Mayúscula después de punto, signo o apertura.
            s = s.replace(Regex("([.!?])\\s+([¿¡]?)(\\p{Ll})")) { it.groupValues[1] + " " + it.groupValues[2] + it.groupValues[3].uppercase() }
            return s.replace(Regex("\\s+"), " ").trim()
        }

        /** Nombre de archivo a partir del título o de las primeras palabras. */
        fun nombrePara(nombre: String?, l: List<Parrafo>): String {
            val base = nombre ?: l.firstOrNull { it.nivel == 1 }?.texto ?: l.firstOrNull()?.texto?.split(" ")?.take(6)?.joinToString(" ") ?: "Documento"
            return base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trimEnd('.', ',').take(60).trim().ifEmpty { "Documento" }
        }
    }
}
