package com.jarvis.asistente.cerebro

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.jarvis.asistente.memoria.Memoria
import com.jarvis.asistente.modelos.Modelos
import com.jarvis.asistente.ordenes.Orden
import com.jarvis.asistente.ordenes.OrdenCelular
import com.jarvis.asistente.util.Registro
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Cerebro local (etapa 4): Gemma 4 E2B en el teléfono, sin internet.
 *
 * Solo se usa cuando las reglas fijas no entendieron la frase. Gemma contesta con un JSON que dice
 * qué acción de la lista quiere hacer, o una respuesta para conversar. Ese JSON se traduce a una
 * [Orden] y pasa por el mismo guardián que las órdenes de las reglas: Gemma no puede inventar
 * acciones, porque cualquier nombre que no esté en la lista se descarta.
 *
 * El modelo se carga al oír «Jarvis» (en paralelo con el saludo) y se libera tras unos minutos sin uso.
 */
object Cerebro {
    private const val PARTE = "Cerebro"
    private const val OCIOSO_MS = 5 * 60_000L
    private const val LIMITE_MS = 12_000L

    private val lock = Any()
    private var engine: Engine? = null
    private var conv: Conversation? = null
    private var convBloqueado = false
    @Volatile private var ultimoUso = 0L
    @Volatile var cargado = false; private set
    @Volatile var motor = ""; private set

    fun disponible(ctx: Context) = Modelos.archivoGemma(ctx) != null

    /** Empieza a cargar Gemma en segundo plano, si no está cargado. */
    fun precargar(ctx: Context) {
        if (cargado || !disponible(ctx)) return
        thread(name = "jarvis-cerebro-carga") {
            try { synchronized(lock) { cargar(ctx) } }
            catch (e: Throwable) { Registro.anotar(ctx, PARTE, "ERROR al cargar Gemma: ${e.javaClass.simpleName}: ${e.message}") }
        }
    }

    /** Nueva conversación: Gemma olvida lo charlado antes (la memoria local se mantiene). */
    fun nuevaCharla() {
        Gemini.nuevaCharla()
        thread(name = "jarvis-cerebro-reset") { synchronized(lock) { cerrarConv() } }
    }

    private fun cerrarConv() {
        try { conv?.close() } catch (_: Throwable) {}
        conv = null
    }

    private fun cargar(ctx: Context): Engine {
        engine?.let { return it }
        val f = Modelos.archivoGemma(ctx) ?: throw IllegalStateException("Gemma no está descargado")
        val pr = ctx.getSharedPreferences("cerebro", Context.MODE_PRIVATE)
        // Después de una falla total no se reintenta en cada «Jarvis» (cada intento puede tumbar la app).
        val pausa = pr.getLong("falla_hasta", 0)
        if (System.currentTimeMillis() < pausa) throw IllegalStateException("Gemma en pausa tras fallar (reintento más tarde)")
        // Si la app se cerró mientras cargaba en GPU (pasa tras actualizar el sistema), esta vez va directo a CPU.
        val murioEn = pr.getString("cargando", null)
        if (murioEn != null) Registro.anotar(ctx, PARTE, "La última vez la app se cerró cargando Gemma en $murioEn")
        val sinGpu = murioEn == "GPU" || pr.getBoolean("sin_gpu", false)
        if (murioEn == "GPU") pr.edit().putBoolean("sin_gpu", true).apply()
        // Si ya se cayó en CPU, no queda otra forma segura: un día sin Gemma (se usa Gemini) en vez de tumbar la app de nuevo.
        if (murioEn == "CPU") {
            pr.edit().remove("cargando").putLong("falla_hasta", System.currentTimeMillis() + 24 * 60 * 60_000L).apply()
            throw IllegalStateException("Gemma tumbó la app también en CPU: en pausa 24 h")
        }
        // Caché propia: la compilada para la versión anterior del sistema puede no servir y hacer fallar la carga.
        val cache = java.io.File(ctx.cacheDir, "gemma").apply { mkdirs() }
        if (murioEn != null) cache.deleteRecursively().also { cache.mkdirs() }
        val t0 = System.currentTimeMillis()
        var error: Throwable? = null
        val gpu: Pair<String, () -> Backend> = "GPU" to { Backend.GPU() }
        val cpu: Pair<String, () -> Backend> = "CPU" to { Backend.CPU() }
        val opciones = if (sinGpu) listOf(cpu) else listOf(gpu, cpu)
        for ((nombre, backend) in opciones) for (intento in 1..2) {
            try {
                pr.edit().putString("cargando", nombre).commit()
                val e = Engine(EngineConfig(modelPath = f.absolutePath, backend = backend(), cacheDir = cache.path))
                e.initialize()
                pr.edit().remove("cargando").remove("falla_hasta").apply()
                engine = e; motor = nombre; cargado = true; ultimoUso = System.currentTimeMillis()
                Registro.anotar(ctx, PARTE, "Gemma cargado en $nombre en ${System.currentTimeMillis() - t0} ms")
                return e
            } catch (e: Throwable) {
                pr.edit().remove("cargando").apply()
                error = e
                Registro.anotar(ctx, PARTE, "Gemma no cargó en $nombre (intento $intento): ${e.javaClass.simpleName}: ${e.message?.take(300)}")
                if (intento == 1) { cache.deleteRecursively(); cache.mkdirs(); ctx.cacheDir.listFiles()?.filter { it.isFile && (it.name.contains("xnnpack") || it.name.endsWith(".cache") || it.name.contains("litertlm")) }?.forEach { it.delete() } }
            }
        }
        pr.edit().putLong("falla_hasta", System.currentTimeMillis() + 6 * 60 * 60_000L).apply()
        throw error ?: IllegalStateException("Gemma no cargó")
    }

    /** Libera la memoria (~2 GB) si hace rato que no se usa. */
    fun liberarSiOcioso(ctx: Context) {
        if (!cargado || System.currentTimeMillis() - ultimoUso < OCIOSO_MS) return
        thread(name = "jarvis-cerebro-libera") {
            synchronized(lock) {
                if (System.currentTimeMillis() - ultimoUso < OCIOSO_MS) return@synchronized
                liberarAhora()
                Registro.anotar(ctx, PARTE, "Gemma liberado por inactividad")
            }
        }
    }

    fun liberar() = synchronized(lock) { liberarAhora() }

    private fun liberarAhora() {
        cerrarConv()
        try { engine?.close() } catch (_: Throwable) {}
        engine = null; cargado = false; motor = ""
    }

    /**
     * Le pasa la frase a Gemma y devuelve la orden que corresponde. [bloqueado]: con el teléfono
     * bloqueado no se le cuenta a Gemma lo que hay en la memoria (podría decirlo en voz alta).
     */
    fun pensar(ctx: Context, texto: String, bloqueado: Boolean): Orden {
        // Gemini (opcional, apagado por defecto): si está activado y hay internet, piensa él.
        if (Gemini.activo(ctx) && Gemini.conInternet(ctx)) {
            val t0 = System.currentTimeMillis()
            try {
                val sinMemoria = bloqueado || !Gemini.compartirMemoria(ctx)
                val crudo = Gemini.pensar(ctx, instrucciones(ctx, bloqueado, sinMemoria), conMemoria(ctx, texto, sinMemoria))
                val orden = traducir(crudo)
                Registro.anotar(ctx, PARTE, "Gemini (${Gemini.ultimoModelo}) pensó en ${System.currentTimeMillis() - t0} ms → ${orden.tipo}")
                if (orden !is Orden.Desconocida) return orden
            } catch (e: Exception) {
                Registro.anotar(ctx, PARTE, "Gemini no respondió (${e.message}); uso Gemma")
            }
            if (!disponible(ctx)) return Orden.Desconocida
        }
        synchronized(lock) {
            val e = cargar(ctx)
            ultimoUso = System.currentTimeMillis()
            if (conv != null && convBloqueado != bloqueado) cerrarConv()
            val c = conv ?: e.createConversation(ConversationConfig(
                systemInstruction = Contents.of(instrucciones(ctx, bloqueado)),
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.6),
            )).also { conv = it; convBloqueado = bloqueado }

            // Si Gemma se queda pensando demasiado, se corta.
            var listo = false
            val vigia = thread(name = "jarvis-cerebro-vigia") {
                try { Thread.sleep(LIMITE_MS) } catch (_: InterruptedException) { return@thread }
                if (!listo) try { c.cancelProcess() } catch (_: Throwable) {}
            }
            val t0 = System.currentTimeMillis()
            val crudo = try {
                c.sendMessage(conMemoria(ctx, texto, bloqueado)).toString().trim()
            } catch (ex: Throwable) {
                listo = true; vigia.interrupt()
                cerrarConv()
                Registro.anotar(ctx, PARTE, "ERROR al pensar: ${ex.javaClass.simpleName}: ${ex.message}")
                return Orden.Desconocida
            }
            listo = true; vigia.interrupt()
            ultimoUso = System.currentTimeMillis()
            val orden = traducir(crudo)
            Registro.anotar(ctx, PARTE, "Pensó en ${System.currentTimeMillis() - t0} ms ($motor) → ${orden.tipo}" +
                if (orden is Orden.Desconocida) " (respuesta no válida)" else "")
            return orden
        }
    }

    /**
     * Texto libre: corrige, resume o traduce [texto] según [instruccion]. Primero Gemini (si está activado y
     * [nube] lo permite) y si no, Gemma. null = ninguno pudo. Llamar fuera del hilo principal.
     */
    fun redactar(ctx: Context, instruccion: String, texto: String, nube: Boolean = true): String? {
        if (nube && Gemini.activo(ctx) && Gemini.conInternet(ctx)) {
            try { return Gemini.redactar(ctx, instruccion, texto) } catch (e: Exception) { Registro.anotar(ctx, PARTE, "Gemini no pudo redactar (${e.message})") }
        }
        if (!disponible(ctx)) return null
        synchronized(lock) {
            val e = cargar(ctx)
            // LiteRT-LM admite una conversación por vez: se cierra la charla en curso.
            cerrarConv()
            ultimoUso = System.currentTimeMillis()
            val c = e.createConversation(ConversationConfig(systemInstruction = Contents.of(instruccion),
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2)))
            val vigia = thread(name = "jarvis-redactar-vigia") {
                try { Thread.sleep(45_000) } catch (_: InterruptedException) { return@thread }
                try { c.cancelProcess() } catch (_: Throwable) {}
            }
            try { return c.sendMessage(texto.take(6_000)).toString().trim().ifEmpty { null } }
            finally { vigia.interrupt(); try { c.close() } catch (_: Throwable) {}; ultimoUso = System.currentTimeMillis() }
        }
    }

    private fun instrucciones(ctx: Context, bloqueado: Boolean, sinMemoria: Boolean = false): String {
        val ahora = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy, HH:mm", Locale("es", "AR")).format(Date())
        val datos = if (bloqueado) "(el teléfono está bloqueado: no hables de datos personales del señor)"
            else if (sinMemoria) "(no disponible en este modo)"
            else Memoria.entradas(ctx).takeLast(30).ifEmpty { null }?.joinToString("\n") { d -> "- " + fechaCorta(d.fecha) + d.texto }
                ?: "(todavía nada)"
        return """
Eres JARVIS, el mayordomo digital del señor, dentro de su teléfono Android. Hablas español con trato de usted y lo llamas «señor». Tu carácter: mayordomo británico, educado, sereno, leal, con un humor seco y sutil. Tus respuestas se leen en voz alta: una o dos frases cortas, sin listas, sin emojis, sin símbolos.

Ahora es $ahora.

Lo que sabes del señor (te lo contó; lo más nuevo al final):
$datos
Si el señor pregunta por algo que te contó («¿dónde dejé las llaves?»), contéstale con esos datos y con los que vengan junto a su mensaje; si dos datos hablan de lo mismo, vale el más nuevo. Si no tienes el dato, dilo sin inventar.

Acciones que puedes hacer en el teléfono (NINGUNA otra):
hora, fecha, bateria, linterna_encender, linterna_apagar, volumen_subir, volumen_bajar, volumen_nivel (campo "nivel" 0 a 100), temporizador (campo "segundos"), alarma (campos "hora" 0 a 23 y "minuto"), abrir_app (campo "app"), llamar (campo "contacto": el nombre o apodo tal como lo dijo el señor), whatsapp (campos "contacto" y "mensaje"; prepara el mensaje, no lo envía), clima (el tiempo en su ciudad; campo "dia": 0 hoy, 1 mañana, 2 pasado mañana… hasta 15; campo "dias": 1, o hasta 7 para un pronóstico de varios días seguidos), alarmas_lista (qué alarmas tiene), musica_siguiente, musica_anterior, musica_pausa, musica_seguir, musica_buscar (campos "busqueda": canción, artista o lista; y "app": "spotify", "youtube" o vacío), tele (televisor por infrarrojo; campo "tecla": encender, vol_mas, vol_menos, silencio, canal_mas, canal_menos, fuente, netflix, youtube, arriba, abajo, izquierda, derecha, ok, atras o inicio; o campo "canal" con el número), modo_noche (el señor se va a dormir), lista_agregar (lista de compras; campo "cosas": lista de textos), lista_leer, buscar_telefono (el señor no encuentra el teléfono), dictar (el señor quiere escribir o dictar un documento de Word; campo opcional "titulo"), navegar (cómo llegar a un lugar; campo "destino"), agenda (qué tiene agendado; campo "dia": 0 hoy, 1 mañana…), pantalla (leer, resumir o traducir lo que se ve en la pantalla; campo "que": "leer", "resumir" o "traducir"), foto (saca una foto con cuenta regresiva; campo "selfie" true/false), mandar_pc (manda a la computadora del señor la última foto, la última captura o un texto; campos "tipo": "foto", "captura" o "texto", y "texto"), enviar_imagen (deja lista en WhatsApp la última captura de pantalla o foto; campos "contacto" y "tipo": "captura" o "foto"), recordatorio (campos "texto" y, o bien "minutos" desde ahora, o bien "hora" 0 a 23, "minuto" y "manana" true/false), despedida (cuando el señor se despide o no necesita nada más).
Llamar y WhatsApp siempre se confirman con el señor antes de hacerse; tú solo los propones.
No puedes enviar SMS, buscar en internet ni nada fuera de esa lista: si te lo piden, dilo con amabilidad y sin inventar. Nunca digas que hiciste algo que no está en la lista.
Las preguntas de cultura general (geografía, historia, ciencia, idiomas, cuentas) contéstalas directamente con lo que sabes. Solo di que no lo sabes cuando se trate de noticias o datos actuales (no tienes internet) o de algo personal del señor que no esté en tu memoria.

Responde SIEMPRE con un único objeto JSON en una sola línea y nada más:
- Para conversar o responder: {"accion":"ninguna","respuesta":"..."}
- Para una acción: {"accion":"nombre", ...campos...}

Ejemplos:
Señor: ponme un temporizador de diez minutos → {"accion":"temporizador","segundos":600}
Señor: está muy oscuro acá → {"accion":"linterna_encender"}
Señor: no escucho nada, más fuerte → {"accion":"volumen_subir"}
Señor: despertame mañana a las seis y media → {"accion":"alarma","hora":6,"minuto":30}
Señor: abrí Spotify → {"accion":"abrir_app","app":"Spotify"}
Señor: tengo ganas de escuchar algo de Charly García → {"accion":"musica_buscar","busqueda":"Charly García","app":""}
Señor: esta canción no me gusta → {"accion":"musica_siguiente"}
Señor: no se escucha la tele → {"accion":"tele","tecla":"vol_mas"}
Señor: nos quedamos sin azúcar → {"accion":"lista_agregar","cosas":["Azúcar"]}
Señor: ¿llevo paraguas? → {"accion":"clima"}
Señor: no me dejes olvidar el cumpleaños de Ana mañana a las diez → {"accion":"recordatorio","texto":"El cumpleaños de Ana","hora":10,"minuto":0,"manana":true}
Señor: bueno, me voy a la cama → {"accion":"modo_noche"}
Señor: tengo que redactar una carta → {"accion":"dictar"}
Señor: ¿qué dice acá? → {"accion":"pantalla","que":"leer"}
Señor: sacame una selfie → {"accion":"foto","selfie":true}
Señor: pasale a Juan la captura que acabo de hacer → {"accion":"enviar_imagen","contacto":"Juan","tipo":"captura"}
Señor: ¿cuál es la capital de Japón? → {"accion":"ninguna","respuesta":"Tokio, señor."}
Señor: ¿cómo estás? → {"accion":"ninguna","respuesta":"Impecable, señor, como siempre. ¿En qué puedo servirle?"}
Señor: quiero hablar con mi hermano → {"accion":"llamar","contacto":"hermano"}
Señor: avisale a Juan por WhatsApp que llego tarde → {"accion":"whatsapp","contacto":"Juan","mensaje":"Llego tarde"}
Señor: mandá un SMS a Pedro → {"accion":"ninguna","respuesta":"Me temo que los SMS no los tengo permitidos, señor; puedo prepararle un WhatsApp."}
""".trim()
    }

    /** «(12/12) » delante de cada dato, para que el modelo sepa cuál es más nuevo. */
    private fun fechaCorta(f: Long): String = if (f <= 0) "" else "(" + SimpleDateFormat("d/M", Locale("es", "AR")).format(Date(f)) + ") "

    /** Agrega al mensaje los datos de la memoria que tienen que ver con lo que pregunta (no con el teléfono bloqueado). */
    private fun conMemoria(ctx: Context, texto: String, sin: Boolean): String {
        if (sin) return texto
        val r = Memoria.relevantes(ctx, texto, 8)
        if (r.isEmpty()) return texto
        return "[Datos guardados que pueden servir: " + r.joinToString("; ") { fechaCorta(it.fecha) + it.texto } + "]\n" + texto
    }

    /** Convierte la respuesta de Gemma en una orden de la lista; si no se puede, Desconocida. */
    fun traducir(crudo: String): Orden {
        val i = crudo.indexOf('{'); val f = crudo.lastIndexOf('}')
        if (i < 0 || f <= i) {
            // Contestó sin JSON: si parece una frase razonable, se usa como charla.
            val limpio = limpiar(crudo)
            return if (limpio.length in 2..300) Orden.Charla(limpio) else Orden.Desconocida
        }
        val j = try { JSONObject(crudo.substring(i, f + 1)) } catch (_: Exception) { return Orden.Desconocida }
        fun entero(k: String): Int? = if (j.has(k)) j.optString(k).trim().toDoubleOrNull()?.toInt() else null
        return when (j.optString("accion").trim().lowercase()) {
            "hora" -> Orden.Hora
            "fecha" -> Orden.Fecha
            "bateria", "batería" -> Orden.Bateria
            "linterna_encender" -> Orden.Linterna(true)
            "linterna_apagar" -> Orden.Linterna(false)
            "volumen_subir" -> Orden.Volumen(delta = +1)
            "volumen_bajar" -> Orden.Volumen(delta = -1)
            "volumen_nivel" -> entero("nivel")?.let { Orden.Volumen(nivel = it.coerceIn(0, 100)) } ?: Orden.Desconocida
            "temporizador" -> entero("segundos")?.takeIf { it in 1..86_400 }?.let { Orden.Temporizador(it) } ?: Orden.Desconocida
            "alarma" -> {
                val h = entero("hora"); val m = entero("minuto") ?: 0
                if (h != null && h in 0..23 && m in 0..59) Orden.Alarma(h, m) else Orden.Desconocida
            }
            "abrir_app" -> j.optString("app").trim().takeIf { it.isNotEmpty() }?.let { Orden.AbrirApp(it) } ?: Orden.Desconocida
            "llamar" -> j.optString("contacto").trim().takeIf { it.isNotEmpty() }?.let { Orden.Llamar(it) } ?: Orden.Desconocida
            "whatsapp" -> j.optString("contacto").trim().takeIf { it.isNotEmpty() }?.let {
                Orden.WhatsApp(it, j.optString("mensaje").trim().takeIf { m -> m.isNotEmpty() })
            } ?: Orden.Desconocida
            "clima" -> Orden.Clima((entero("dia") ?: 0).coerceIn(0, 15), (entero("dias") ?: 1).coerceIn(1, 7))
            "alarmas_lista" -> Orden.ListarAlarmas
            "foto" -> Orden.Foto(j.optBoolean("selfie", false))
            "enviar_imagen" -> j.optString("contacto").trim().takeIf { it.isNotEmpty() }?.let {
                Orden.EnviarImagen(it, !j.optString("tipo").trim().lowercase().startsWith("foto"))
            } ?: Orden.Desconocida
            "recordatorio" -> {
                val texto = j.optString("texto").trim()
                val min = entero("minutos")
                val h = entero("hora"); val mi = entero("minuto") ?: 0
                val cuando: Long? = when {
                    min != null && min in 1..(7 * 24 * 60) -> System.currentTimeMillis() + min * 60_000L
                    h != null && h in 0..23 && mi in 0..59 -> java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, mi)
                        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                        if (j.optBoolean("manana") || timeInMillis <= System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1)
                    }.timeInMillis
                    else -> null
                }
                if (texto.isEmpty() || cuando == null) Orden.Desconocida else Orden.Recordatorio(cuando, texto.replaceFirstChar { it.uppercase() })
            }
            "musica_siguiente" -> Orden.MusicaTecla("siguiente")
            "musica_anterior" -> Orden.MusicaTecla("anterior")
            "musica_pausa" -> Orden.MusicaTecla("pausa")
            "musica_seguir" -> Orden.MusicaTecla("seguir")
            "musica_buscar" -> j.optString("busqueda").trim().takeIf { it.length >= 2 }?.let {
                Orden.MusicaBuscar(it, j.optString("app").trim().takeIf { a -> a.isNotEmpty() })
            } ?: Orden.MusicaTecla("seguir")
            "tele" -> entero("canal")?.takeIf { it in 0..9999 }?.let { Orden.Tele("canal", canal = it) }
                ?: j.optString("tecla").trim().lowercase().takeIf { it in setOf("encender", "vol_mas", "vol_menos", "silencio", "canal_mas", "canal_menos", "fuente", "netflix", "youtube", "arriba", "abajo", "izquierda", "derecha", "ok", "atras", "inicio") }
                    ?.let { Orden.Tele(it, if (it.startsWith("vol")) 3 else 1) } ?: Orden.Desconocida
            "modo_noche" -> Orden.ModoNoche
            "lista_agregar" -> j.optJSONArray("cosas")?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }
                ?.takeIf { it.isNotEmpty() }?.let { Orden.ListaAgregar(it.take(10)) } ?: Orden.Desconocida
            "lista_leer" -> Orden.ListaLeer
            "buscar_telefono" -> Orden.Buscame
            "mandar_pc" -> when (val tipo = j.optString("tipo").trim().lowercase()) {
                "captura", "foto" -> Orden.MandarAPc(tipo, null)
                else -> j.optString("texto").trim().takeIf { it.isNotEmpty() }?.let { Orden.MandarAPc("texto", it) } ?: Orden.Desconocida
            }
            "dictar" -> OrdenCelular.Dictar(j.optString("titulo").trim().ifEmpty { null })
            "navegar" -> j.optString("destino").trim().takeIf { it.isNotEmpty() }?.let { OrdenCelular.Navegar(it) } ?: Orden.Desconocida
            "agenda" -> OrdenCelular.LeerAgenda((entero("dia") ?: 0).coerceIn(0, 60))
            "pantalla" -> j.optString("que").trim().lowercase().let { OrdenCelular.Pantalla(if (it == "resumir" || it == "traducir") it else "leer") }
            "despedida" -> Orden.Despedida
            "ninguna", "" -> limpiar(j.optString("respuesta")).takeIf { it.length >= 2 }?.let { Orden.Charla(it.take(400)) } ?: Orden.Desconocida
            // Una acción que no está en la lista: se descarta (aunque traiga una respuesta).
            else -> Orden.Desconocida
        }
    }

    private fun limpiar(t: String) = t.replace(Regex("[*_#`{}\\[\\]]"), "").replace(Regex("\\s+"), " ").trim()
}
