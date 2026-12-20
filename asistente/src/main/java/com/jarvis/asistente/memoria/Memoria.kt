package com.jarvis.asistente.memoria

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

/**
 * Memoria a largo plazo de JARVIS: datos que el señor le contó («recordá que las llaves están en el cajón»).
 * Cada dato guarda la fecha en que se dijo. Hasta [MAXIMO] datos; un dato nuevo sobre lo mismo
 * («las llaves están en el auto») reemplaza al viejo. Vive solo en la memoria interna de la app
 * (memoria.json); no se sube a ningún lado, no va al registro y se borra al desinstalar o con «olvidá todo».
 */
object Memoria {
    const val MAXIMO = 1000
    private val lock = Any()

    class Dato(val texto: String, val fecha: Long)

    private fun archivo(ctx: Context) = File(ctx.filesDir, "memoria.json")

    /** Todos los datos, del más viejo al más nuevo. Lee también el formato viejo (solo textos). */
    fun entradas(ctx: Context): List<Dato> {
        val f = archivo(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val a = JSONArray(f.readText())
            (0 until a.length()).mapNotNull { i ->
                when (val v = a.get(i)) {
                    is JSONObject -> v.optString("t").takeIf { it.isNotBlank() }?.let { Dato(it, v.optLong("f", 0L)) }
                    is String -> Dato(v, 0L)
                    else -> null
                }
            }
        } catch (_: Exception) { emptyList() }
    }

    /** Solo los textos (pantalla de memoria). */
    fun datos(ctx: Context): List<String> = entradas(ctx).map { it.texto }

    private fun guardar(ctx: Context, lista: List<Dato>) {
        val f = archivo(ctx)
        val tmp = File(f.path + ".tmp")
        val a = JSONArray()
        lista.forEach { a.put(JSONObject().put("t", it.texto).put("f", it.fecha)) }
        tmp.writeText(a.toString())
        tmp.renameTo(f)
    }

    /** Agrega un dato. Devuelve true si reemplazó a uno viejo sobre lo mismo. */
    fun recordar(ctx: Context, dato: String): Boolean {
        val limpio = dato.trim().trimEnd('.', ' ').replaceFirstChar { it.uppercase() }
        if (limpio.isEmpty()) return false
        synchronized(lock) {
            val nuevo = tema(limpio)
            val antes = entradas(ctx)
            val lista = antes.filter { d ->
                !d.texto.equals(limpio, ignoreCase = true) && !(nuevo != null && tema(d.texto) == nuevo)
            }.toMutableList()
            val reemplazo = antes.size - lista.size > 0 && antes.none { it.texto.equals(limpio, ignoreCase = true) }
            lista.add(Dato(limpio, System.currentTimeMillis()))
            while (lista.size > MAXIMO) lista.removeAt(0)
            guardar(ctx, lista)
            return reemplazo
        }
    }

    // ------------------------------------------------------------ búsqueda

    private fun norm(t: String): String =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9ñ ]"), " ").replace(Regex("\\s+"), " ").trim()

    private val VACIAS = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "al", "a", "en", "y", "o", "que", "se", "me", "mi", "mis",
        "tu", "su", "sus", "lo", "le", "les", "es", "son", "esta", "estan", "este", "esto", "eso", "por", "para", "con", "sin",
        "donde", "cuando", "como", "cual", "quien", "que", "deje", "puse", "guarde", "dejo", "jarvis", "senor", "hay", "tengo",
        "tiene", "era", "fue", "muy", "mas", "ya", "no", "si", "sabes", "acordas", "recordas", "decime", "dime", "te", "nos",
    )

    /** Raíz simple: sin plural ni género, para que «llave» encuentre «llaves». */
    private fun raiz(p: String): String = when {
        p.length > 4 && p.endsWith("es") -> p.dropLast(2)
        p.length > 3 && (p.endsWith("s") || p.endsWith("a") || p.endsWith("o")) -> p.dropLast(1)
        else -> p
    }

    private fun claves(t: String): Set<String> =
        norm(t).split(" ").filter { it.length > 2 && it !in VACIAS }.map(::raiz).toSet()

    /**
     * El «tema» de un dato, para reemplazar el viejo cuando cambia: «las llaves están en X» y
     * «dejé las llaves en Y» tienen el mismo tema (llaves + dónde). Null si no se reconoce la forma.
     */
    private fun tema(t: String): String? {
        val n = norm(t)
        Regex("^(?:deje|puse|guarde|estacione|estaciono|tengo) (?:el |la |los |las |mi |mis )?(.+?) (?:en|arriba de|abajo de|debajo de|dentro de|detras de|al lado de|junto a) ").find(n)
            ?.let { return "donde:" + claves(it.groupValues[1]).sorted().joinToString(" ") }
        Regex("^(?:el |la |los |las |mi |mis )?(.+?) (?:esta|estan|quedo|quedaron) (?:en|arriba de|abajo de|debajo de|dentro de|detras de|al lado de|junto a) ").find(n)
            ?.let { return "donde:" + claves(it.groupValues[1]).sorted().joinToString(" ") }
        Regex("^(?:el |la |los |las |mi |mis )?(.+?) (?:se llama|se llaman) ").find(n)
            ?.let { return "nombre:" + claves(it.groupValues[1]).sorted().joinToString(" ") }
        Regex("^(?:el |la |mi )?(?:cumpleanos|cumple) de (.+?) (?:es|cae) ").find(n)
            ?.let { return "cumple:" + claves(it.groupValues[1]).sorted().joinToString(" ") }
        Regex("^(?:el |la |los |las |mi |mis )?(.+?) (?:es|son) (?:el|la|los|las) ").find(n)
            ?.let { c -> val k = claves(c.groupValues[1]); if (k.size in 1..3) return "es:" + k.sorted().joinToString(" ") }
        return null
    }

    /** Los datos que más tienen que ver con [pregunta] (más nuevos primero en caso de empate). */
    fun relevantes(ctx: Context, pregunta: String, cuantos: Int = 8): List<Dato> {
        val q = claves(pregunta)
        if (q.isEmpty()) return emptyList()
        val todos = entradas(ctx)
        return todos.withIndex().map { (i, d) ->
            val k = claves(d.texto)
            val comunes = q.count { it in k }
            Triple(d, comunes, i)
        }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<Dato, Int, Int>> { it.second }.thenByDescending { it.third })
            .take(cuantos).map { it.first }
    }

    /** Mejor respuesta directa (sin modelos) a una pregunta: el dato que comparte más palabras clave. */
    fun responder(ctx: Context, pregunta: String): Dato? {
        val q = claves(pregunta)
        if (q.isEmpty()) return null
        val mejor = relevantes(ctx, pregunta, 1).firstOrNull() ?: return null
        val comunes = q.count { it in claves(mejor.texto) }
        // Con preguntas largas se exige más de una palabra en común.
        return if (comunes >= 1 && (q.size <= 2 || comunes >= 2 || comunes * 2 >= q.size)) mejor else null
    }

    /** Olvida los datos que contengan todas las palabras importantes de [que]. Devuelve cuántos borró. */
    fun olvidar(ctx: Context, que: String, normalizar: (String) -> String): Int {
        val palabras = normalizar(que).split(" ").filter { it.length > 2 }
        if (palabras.isEmpty()) return 0
        synchronized(lock) {
            val lista = entradas(ctx)
            val quedan = lista.filterNot { d -> val n = normalizar(d.texto); palabras.all { n.contains(it) } }
            guardar(ctx, quedan)
            return lista.size - quedan.size
        }
    }

    /** Borra un dato exacto (desde la pantalla de memoria). */
    fun borrar(ctx: Context, dato: String) { synchronized(lock) { guardar(ctx, entradas(ctx).filter { it.texto != dato }) } }

    fun olvidarTodo(ctx: Context) { synchronized(lock) { archivo(ctx).delete() } }

    /** «el 12 de diciembre» / «hoy» / «ayer», para decir cuándo se lo contó. */
    fun cuando(fecha: Long): String {
        if (fecha <= 0) return ""
        val c = java.util.Calendar.getInstance()
        val hoy = c.get(java.util.Calendar.YEAR) * 400 + c.get(java.util.Calendar.DAY_OF_YEAR)
        c.timeInMillis = fecha
        val dia = c.get(java.util.Calendar.YEAR) * 400 + c.get(java.util.Calendar.DAY_OF_YEAR)
        val meses = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
        return when (hoy - dia) {
            0 -> "hoy"
            1 -> "ayer"
            else -> "el ${c.get(java.util.Calendar.DAY_OF_MONTH)} de ${meses[c.get(java.util.Calendar.MONTH)]}"
        }
    }
}
