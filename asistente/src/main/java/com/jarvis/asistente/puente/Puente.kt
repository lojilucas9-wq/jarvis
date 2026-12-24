package com.jarvis.asistente.puente

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.jarvis.asistente.util.Registro
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Puente con la computadora por Wi‑Fi (sin instalar nada en la PC): un servidor web chiquito dentro del
 * teléfono. En la PC se abre http://<IP del teléfono>:8080 en el navegador; la primera vez pide el código de
 * 6 números que muestra JARVIS. Solo acepta equipos de la red local y emparejados. Nada sale a internet.
 * El registro anota solo tipos y tamaños, nunca textos ni nombres de archivos.
 */
object Puente {
    const val PUERTO = 8080
    /** Página segura (https, certificado propio del teléfono): la necesitan la cámara web y la captura de pantalla de la PC. */
    const val PUERTO_SEGURO = 8443
    private const val PARTE = "Computadora"
    private const val MAX_SUBIDA = 500L * 1024 * 1024
    private val azar = SecureRandom()
    private val lock = Object()
    private val main = Handler(Looper.getMainLooper())

    @Volatile var encendido = false; private set
    @Volatile var codigo: String = ""; private set
    private var codigoHasta = 0L
    private var intentos = 0
    private var servidor: ServerSocket? = null
    private var servidorSeguro: ServerSocket? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private lateinit var app: Context

    /** Lo que espera ser recogido por la PC. */
    class Item(val id: Int, val tipo: String, val texto: String?, val nombre: String?, val archivo: File?, val tam: Long, val cuando: Long)
    private val bandeja = ArrayList<Item>()
    private var siguienteId = 1
    @Volatile var ultimaVisita = 0L; private set

    /** Avisos al resto de la app (JARVIS habla, notificación…). */
    var alRecibir: ((tipo: String, detalle: String?) -> Unit)? = null
    var alCambiar: (() -> Unit)? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("puente", Context.MODE_PRIVATE)
    fun emparejados(ctx: Context): Int = prefs(ctx).getStringSet("tokens", emptySet())!!.size
    fun olvidarEquipos(ctx: Context) { prefs(ctx).edit().remove("tokens").apply(); Registro.anotar(ctx, PARTE, "Equipos emparejados olvidados") }

    /** Dirección para escribir en el navegador de la PC, o null sin Wi‑Fi. */
    fun direccion(ctx: Context): String? = ipLocal(ctx)?.let { "http://$it:$PUERTO" }
    fun direccionSegura(ctx: Context): String? = ipLocal(ctx)?.let { "https://$it:$PUERTO_SEGURO" }

    private fun ipLocal(ctx: Context): String? {
        // 1) Wi‑Fi de la casa (el teléfono conectado como cliente).
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val props: List<LinkProperties> = cm.allNetworks.mapNotNull { cm.getLinkProperties(it) }
        for (lp in props) if (lp.interfaceName?.startsWith("wlan") == true) for (la in lp.linkAddresses) {
            val a = la.address
            if (a is Inet4Address && a.isSiteLocalAddress) return a.hostAddress
        }
        // 2) Punto de acceso del propio teléfono (la PC conectada a él): no figura como «red» en Android.
        //    Se excluyen los datos móviles (rmnet/ccmni), que también pueden tener direcciones 10.x.
        try {
            val ifs = java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !Regex("^(rmnet|ccmni|dummy|tun|ppp|v4-)").containsMatchIn(it.name) }
                .sortedByDescending { Regex("^(ap|swlan|softap|wlan)").containsMatchIn(it.name) }
            for (ni in ifs) for (a in ni.inetAddresses.toList()) if (a is Inet4Address && a.isSiteLocalAddress) return a.hostAddress
        } catch (_: Exception) {}
        return null
    }

    fun nuevoCodigo() {
        codigo = (100000 + azar.nextInt(900000)).toString()
        codigoHasta = System.currentTimeMillis() + 15 * 60_000L
        intentos = 0
    }

    fun encender(ctx: Context): Boolean {
        app = ctx.applicationContext
        if (encendido) return true
        val s = try { ServerSocket(PUERTO, 16, InetAddress.getByName("0.0.0.0")) } catch (e: Exception) {
            Registro.anotar(app, PARTE, "ERROR al abrir el puerto $PUERTO: ${e.message}"); return false
        }
        s.reuseAddress = true
        servidor = s
        encendido = true
        nuevoCodigo()
        wifiLock = app.getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "jarvis:puente").apply { setReferenceCounted(false); acquire() }
        aceptar(s)
        servidorSeguro = try { Tls.servidor(app, PUERTO_SEGURO) } catch (e: Exception) {
            Registro.anotar(app, PARTE, "Página segura no disponible: ${e.javaClass.simpleName}: ${e.message}"); null
        }
        servidorSeguro?.let { aceptar(it) }
        Registro.anotar(app, PARTE, "Conexión con la computadora ENCENDIDA (puerto $PUERTO)")
        alCambiar?.invoke()
        return true
    }

    private fun aceptar(s: ServerSocket) = thread(name = "jarvis-puente-${s.localPort}") {
        while (encendido) {
            val c = try { s.accept() } catch (_: Exception) { break }
            thread(name = "jarvis-puente-cliente") { atender(c) }
        }
    }

    fun apagar() {
        if (!encendido) return
        encendido = false
        try { servidor?.close() } catch (_: Exception) {}
        try { servidorSeguro?.close() } catch (_: Exception) {}
        servidor = null; servidorSeguro = null
        try { wifiLock?.release() } catch (_: Exception) {}
        wifiLock = null
        synchronized(lock) { lock.notifyAll() }
        Registro.anotar(app, PARTE, "Conexión con la computadora apagada")
        alCambiar?.invoke()
    }

    // ------------------------------------------------------------ del teléfono a la PC

    fun enviarTexto(texto: String) = agregar("texto", texto, null, null, texto.length.toLong())

    /** Copia el contenido de [uri] a la bandeja para que la PC lo descargue. */
    fun enviarArchivo(ctx: Context, uri: Uri, nombre: String?): Boolean {
        val dir = File(ctx.cacheDir, "puente").apply { mkdirs() }
        val nom = (nombre ?: nombreDe(ctx, uri) ?: "archivo").replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val f = File(dir, "${System.nanoTime()}_$nom")
        val n = ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } ?: return false
        agregar("archivo", null, nom, f, n)
        return true
    }

    /** Gestos: una página o video abierto en el teléfono; la página de gestos de la PC lo abre sola. */
    fun enviarEnlace(url: String, titulo: String?) = agregar("enlace", url, titulo ?: url, null, url.length.toLong())

    /** Gestos: texto agarrado con la mano (la PC lo muestra en grande y lo copia). */
    fun enviarTextoGesto(texto: String) = agregar("texto", texto, "Gesto", null, texto.length.toLong())

    fun enviarBytes(ctx: Context, nombre: String, datos: ByteArray) {
        val dir = File(ctx.cacheDir, "puente").apply { mkdirs() }
        val f = File(dir, "${System.nanoTime()}_$nombre").apply { writeBytes(datos) }
        agregar("archivo", null, nombre, f, datos.size.toLong())
    }

    private fun nombreDe(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) { null }

    private fun agregar(tipo: String, texto: String?, nombre: String?, archivo: File?, tam: Long) {
        synchronized(lock) {
            bandeja.add(Item(siguienteId++, tipo, texto, nombre, archivo, tam, System.currentTimeMillis()))
            // Se guardan los últimos 30; los archivos viejos se borran.
            while (bandeja.size > 30) bandeja.removeAt(0).archivo?.delete()
            lock.notifyAll()
        }
        if (::app.isInitialized) Registro.anotar(app, PARTE, "Enviado a la computadora: $tipo (${tam / 1024} KB)")
    }

    /** ¿Hay una PC mirando la página ahora (en el último minuto)? */
    fun pcConectada() = System.currentTimeMillis() - ultimaVisita < 60_000

    // ------------------------------------------------------------ servidor HTTP

    private class Pedido(val metodo: String, val ruta: String, val consulta: Map<String, String>, val cabeceras: Map<String, String>, val cuerpo: InputStream, val largo: Long)

    private fun atender(s: Socket) {
        s.use { sock ->
            try {
                val remoto = sock.inetAddress
                // Solo la red local (192.168.x, 10.x, 172.16-31.x) y el propio teléfono.
                if (!(remoto.isSiteLocalAddress || remoto.isLoopbackAddress || remoto.isLinkLocalAddress)) return
                sock.soTimeout = 60_000
                val ent = BufferedInputStream(sock.getInputStream())
                val sal = sock.getOutputStream()
                val p = leerPedido(ent) ?: return
                responder(p, sal)
            } catch (_: Exception) {
            }
        }
    }

    private fun linea(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = i.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 8192) return null
        }
    }

    private fun leerPedido(i: InputStream): Pedido? {
        val primera = linea(i) ?: return null
        val partes = primera.split(" ")
        if (partes.size < 2) return null
        val cab = HashMap<String, String>()
        while (true) {
            val l = linea(i) ?: break
            if (l.isEmpty()) break
            val k = l.indexOf(':')
            if (k > 0) cab[l.substring(0, k).trim().lowercase()] = l.substring(k + 1).trim()
            if (cab.size > 60) return null
        }
        val (ruta, q) = partes[1].split("?", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val consulta = q.split("&").filter { it.contains("=") }.associate {
            val (a, b) = it.split("=", limit = 2); URLDecoder.decode(a, "UTF-8") to URLDecoder.decode(b, "UTF-8")
        }
        val largo = cab["content-length"]?.toLongOrNull() ?: 0L
        return Pedido(partes[0].uppercase(), ruta, consulta, cab, i, largo)
    }

    private fun leerTexto(p: Pedido, max: Int = 200_000): String {
        if (p.largo > max) throw IllegalArgumentException("demasiado largo")
        val b = ByteArray(p.largo.toInt())
        var n = 0
        while (n < b.size) { val r = p.cuerpo.read(b, n, b.size - n); if (r < 0) break; n += r }
        return String(b, 0, n, Charsets.UTF_8)
    }

    private fun enviar(o: OutputStream, codigo: Int, tipo: String, cuerpo: ByteArray, extra: String = "") {
        val estado = when (codigo) { 200 -> "OK"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"; 413 -> "Payload Too Large"; else -> "Error" }
        o.write(("HTTP/1.1 $codigo $estado\r\nContent-Type: $tipo\r\nContent-Length: ${cuerpo.size}\r\n" +
            "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n$extra\r\n").toByteArray())
        o.write(cuerpo); o.flush()
    }

    private fun json(o: OutputStream, j: Any, codigo: Int = 200) = enviar(o, codigo, "application/json; charset=utf-8", j.toString().toByteArray())

    private fun autorizado(p: Pedido): Boolean {
        val t = p.cabeceras["x-jarvis"] ?: return false
        return t.length >= 32 && prefs(app).getStringSet("tokens", emptySet())!!.contains(t)
    }

    private fun responder(p: Pedido, o: OutputStream) {
        when {
            p.metodo == "GET" && (p.ruta == "/" || p.ruta == "/index.html") -> {
                val html = app.assets.open("puente/index.html").use { it.readBytes() }
                enviar(o, 200, "text/html; charset=utf-8", html)
            }
            p.metodo == "GET" && p.ruta.startsWith("/gestos/") -> estatico(p.ruta.removePrefix("/gestos/"), o)
            p.metodo == "POST" && p.ruta == "/api/emparejar" -> emparejar(p, o)
            !p.ruta.startsWith("/api/") -> enviar(o, 404, "text/plain", "No existe".toByteArray())
            !autorizado(p) -> json(o, JSONObject().put("error", "sin emparejar"), 401)
            else -> {
                ultimaVisita = System.currentTimeMillis()
                when {
                    p.metodo == "GET" && p.ruta == "/api/eventos" -> eventos(p, o)
                    p.metodo == "GET" && p.ruta.startsWith("/api/archivo/") -> descargar(p, o)
                    p.metodo == "POST" && p.ruta == "/api/texto" -> {
                        val t = leerTexto(p).trim()
                        if (t.isNotEmpty()) {
                            Registro.anotar(app, PARTE, "Texto recibido de la computadora (${t.length} caracteres)")
                            main.post { alRecibir?.invoke("texto", t) }
                        }
                        json(o, JSONObject().put("ok", true))
                    }
                    p.metodo == "POST" && p.ruta == "/api/portapapeles" -> {
                        val t = leerTexto(p)
                        main.post {
                            try {
                                app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Desde la computadora", t))
                                Registro.anotar(app, PARTE, "Portapapeles recibido de la computadora (${t.length} caracteres)")
                                alRecibir?.invoke("portapapeles", null)
                            } catch (e: Exception) { Registro.anotar(app, PARTE, "ERROR portapapeles: ${e.message}") }
                        }
                        json(o, JSONObject().put("ok", true))
                    }
                    p.metodo == "POST" && p.ruta == "/api/subir" -> subir(p, o)
                    p.metodo == "POST" && p.ruta == "/api/orden" -> {
                        val t = leerTexto(p, 2000).trim()
                        val r = try { Ordenes.desdeLaPc(app, t) } catch (e: Exception) { "No pude hacerlo: ${e.javaClass.simpleName}" }
                        json(o, JSONObject().put("respuesta", r))
                    }
                    else -> enviar(o, 404, "text/plain", "No existe".toByteArray())
                }
            }
        }
    }

    /** Archivos de la página de gestos (librería de manos y su modelo), desde los assets de la app. */
    private fun estatico(nombre: String, o: OutputStream) {
        if (!Regex("^[A-Za-z0-9_.-]+$").matches(nombre)) return enviar(o, 404, "text/plain", "No existe".toByteArray())
        val ruta = if (nombre.endsWith(".task")) "modelos_mano/$nombre" else "gestos/$nombre"
        val tipo = when {
            nombre.endsWith(".html") -> "text/html; charset=utf-8"
            nombre.endsWith(".js") || nombre.endsWith(".mjs") -> "text/javascript; charset=utf-8"
            nombre.endsWith(".wasm") -> "application/wasm"
            else -> "application/octet-stream"
        }
        val datos = try { app.assets.open(ruta).use { it.readBytes() } } catch (_: Exception) { return enviar(o, 404, "text/plain", "No existe".toByteArray()) }
        // La librería y el modelo no cambian entre versiones de la app: se pueden guardar en el navegador.
        o.write(("HTTP/1.1 200 OK\r\nContent-Type: $tipo\r\nContent-Length: ${datos.size}\r\n" +
            (if (nombre.endsWith(".html")) "Cache-Control: no-store\r\n" else "Cache-Control: max-age=86400\r\n") +
            "Connection: close\r\n\r\n").toByteArray())
        o.write(datos); o.flush()
    }

    private fun emparejar(p: Pedido, o: OutputStream) {
        val dado = try { JSONObject(leerTexto(p, 1000)).optString("codigo").trim() } catch (_: Exception) { "" }
        synchronized(lock) {
            if (System.currentTimeMillis() > codigoHasta || intentos >= 5) nuevoCodigo()
            if (dado.length != 6 || dado != codigo) {
                intentos++
                Registro.anotar(app, PARTE, "Intento de emparejar con código equivocado ($intentos/5)")
                if (intentos >= 5) nuevoCodigo()
                main.post { alCambiar?.invoke() }
                return json(o, JSONObject().put("error", "código incorrecto"), 403)
            }
            val token = ByteArray(24).also { azar.nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val set = LinkedHashSet(prefs(app).getStringSet("tokens", emptySet())!!)
            set.add(token)
            while (set.size > 5) set.remove(set.first())
            prefs(app).edit().putStringSet("tokens", set).apply()
            nuevoCodigo() // el código sirve una sola vez
            Registro.anotar(app, PARTE, "Computadora emparejada (${set.size} en total)")
            main.post { alCambiar?.invoke(); alRecibir?.invoke("emparejada", null) }
            json(o, JSONObject().put("token", token))
        }
    }

    /** Espera hasta 25 s a que haya algo nuevo para la PC (después de [desde]). */
    private fun eventos(p: Pedido, o: OutputStream) {
        val desde = p.consulta["desde"]?.toIntOrNull() ?: 0
        val limite = System.currentTimeMillis() + 25_000
        val nuevos = synchronized(lock) {
            var l = bandeja.filter { it.id > desde }
            while (l.isEmpty() && encendido && System.currentTimeMillis() < limite) {
                lock.wait(maxOf(1, limite - System.currentTimeMillis()))
                l = bandeja.filter { it.id > desde }
            }
            l
        }
        val a = JSONArray()
        nuevos.forEach { a.put(JSONObject().put("id", it.id).put("tipo", it.tipo).put("texto", it.texto).put("nombre", it.nombre).put("tam", it.tam).put("cuando", it.cuando)) }
        json(o, JSONObject().put("items", a).put("ultimo", synchronized(lock) { siguienteId - 1 }))
    }

    private fun descargar(p: Pedido, o: OutputStream) {
        val id = p.ruta.substringAfterLast('/').toIntOrNull()
        val it = synchronized(lock) { bandeja.firstOrNull { b -> b.id == id } }
        val f = it?.archivo
        if (f == null || !f.exists()) return enviar(o, 404, "text/plain", "Ya no está".toByteArray())
        val nombre = Uri.encode(it.nombre ?: "archivo")
        o.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${f.length()}\r\n" +
            "Content-Disposition: attachment; filename*=UTF-8''$nombre\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        f.inputStream().use { i -> i.copyTo(o) }
        o.flush()
    }

    /** Archivo de la PC al teléfono: se guarda en Descargas/JARVIS. */
    private fun subir(p: Pedido, o: OutputStream) {
        if (p.largo <= 0 || p.largo > MAX_SUBIDA) return json(o, JSONObject().put("error", "tamaño no permitido (máx. 500 MB)"), 413)
        val nombre = (p.consulta["nombre"] ?: "archivo").replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "archivo" }
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, nombre)
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/JARVIS")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val cr = app.contentResolver
        val uri = cr.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v)
            ?: return json(o, JSONObject().put("error", "no se pudo guardar"), 500)
        var n = 0L
        try {
            cr.openOutputStream(uri)!!.use { out ->
                val buf = ByteArray(64 * 1024)
                while (n < p.largo) {
                    val r = p.cuerpo.read(buf, 0, minOf(buf.size.toLong(), p.largo - n).toInt())
                    if (r < 0) break
                    out.write(buf, 0, r); n += r
                }
            }
            if (n < p.largo) throw IllegalStateException("subida incompleta")
            v.clear(); v.put(MediaStore.Downloads.IS_PENDING, 0)
            cr.update(uri, v, null, null)
        } catch (e: Exception) {
            try { cr.delete(uri, null, null) } catch (_: Exception) {}
            Registro.anotar(app, PARTE, "ERROR al recibir un archivo: ${e.message}")
            return json(o, JSONObject().put("error", "falló la subida"), 500)
        }
        Registro.anotar(app, PARTE, "Archivo recibido de la computadora (${n / 1024} KB) en Descargas/JARVIS")
        main.post { alRecibir?.invoke(if (nombre.startsWith("Gesto_")) "gesto" else "archivo", uri.toString()) }
        json(o, JSONObject().put("ok", true))
    }
}
