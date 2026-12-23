package com.jarvis.asistente.ordenes

import android.content.Context
import com.jarvis.asistente.rutinas.Rutinas

/** Varias órdenes en una frase: «apagá la tele, poné la alarma a las 7 y buenas noches». También despliega las rutinas. */
object Cadena {
    /** Palabras con las que empieza una orden: solo ahí se corta la frase. */
    private const val INICIO = "(?:apag[aá]|prend[eé]|encend[eé]|activ[aá]|desactiv[aá]|pon[eé](?:me)?|abr[ií](?:me)?|sub[ií](?:le|me)?|baj[aá](?:le|me)?|sac[aá](?:me)?|dec[ií]me|" +
        "despert[aá]me|record[aá]me|anot[aá](?:me)?|agend[aá](?:me)?|agreg[aá]|paus[aá]|silenci[aá]|llam[aá]|mand[aá](?:le)?|le[eé]me|llev[aá]me|busc[aá](?:me)?|grab[aá](?:me)?|" +
        "buenas noches|modo noche|me voy a dormir|qu[eé] hora|qu[eé] tiempo|c[oó]mo est[aá] el clima|cu[aá]nta bater[ií]a)"
    private val CORTE = Regex("(?:\\s*[,.;]\\s*|\\s+)(?:(?:y|e|despu[eé]s|luego|tambi[eé]n|adem[aá]s)[,]?\\s+)*(?=$INICIO(?![\\p{L}]))", RegexOption.IGNORE_CASE)
    private val EMPIEZA = Regex("^(?:jarvis[,.]?\\s+)?$INICIO(?![\\p{L}])", RegexOption.IGNORE_CASE)
    const val MAXIMO = 8

    /** Órdenes cuyo contenido es texto libre: si no van al final, no se sabe dónde terminan. */
    private fun esLibre(o: Orden) = o is Orden.Recordar || o is Orden.WhatsApp || o is Orden.EnviarImagen || o is Orden.MandarAPc || o is Orden.Charla ||
        o is Orden.Consultar || o is Orden.Olvidar || o is Orden.Recordatorio || o is OrdenCelular.PublicarTexto || o is OrdenCelular.CrearCita

    private fun esModo(o: Orden) = o is OrdenCelular.Dictar || o is OrdenCelular.SeguirDocumento || o is OrdenCelular.CrearRutina

    /** Partes de la frase, o null si es una sola orden (o si alguna parte no se entiende: entonces no se adivina). */
    fun partir(texto: String): List<String>? {
        val limpio = texto.trim().trimEnd('.', '!', '?')
        if (!EMPIEZA.containsMatchIn(limpio)) return null
        val partes = limpio.split(CORTE).map { it.trim(' ', ',', '.') }.filter { it.isNotEmpty() && !Regex("jarvis", RegexOption.IGNORE_CASE).matches(it) }
        if (partes.size !in 2..MAXIMO) return null
        val ordenes = partes.map { Interprete.interpretar(it) }
        if (ordenes.any { it is Orden.Desconocida || it is Orden.Charla }) return null
        if (ordenes.dropLast(1).any { esLibre(it) || esModo(it) || it.riesgo == Riesgo.ALTO }) return null
        return partes
    }

    fun sirveEnRutina(o: Orden) = o.riesgo != Riesgo.ALTO && !esModo(o) && o !is Orden.Desconocida && o !is Orden.Charla && o !is Orden.Consultar &&
        o !is Orden.Despedida && o !is Orden.Cancelar && o !is Orden.Apagar && o !is OrdenCelular.HacerRutina && o !is OrdenCelular.BorrarRutina && o !is OrdenCelular.Pantalla

    /**
     * Todas las órdenes de una frase, en orden. Una sola casi siempre; varias si es una cadena o una
     * rutina (dicha con «rutina …» o solo por su nombre).
     */
    fun ordenes(ctx: Context, texto: String): List<Orden> {
        val directa = Rutinas.buscar(ctx, Interprete.normalizar(texto).removePrefix("jarvis "))
        if (directa != null) return deRutina(directa.pasos)
        partir(texto)?.let { p -> return p.map { Interprete.interpretar(it) } }
        val una = Interprete.interpretar(texto)
        if (una is OrdenCelular.HacerRutina) Rutinas.buscar(ctx, una.nombre)?.let { return deRutina(it.pasos) }
        return listOf(una)
    }

    fun deRutina(pasos: List<String>) = pasos.map { Interprete.interpretar(it) }.filter { sirveEnRutina(it) }.ifEmpty { listOf(Orden.Charla("Esa rutina no tiene pasos que sepa hacer, señor.")) }
}
