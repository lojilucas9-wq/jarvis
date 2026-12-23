package com.jarvis.asistente.cerebro

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.jarvis.asistente.util.Claves
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Gemini en la nube (etapa 6), OPCIONAL y APAGADO por defecto. Solo se usa si el señor lo activa en
 * los ajustes y cargó su propia clave gratuita de Google AI Studio. Plan gratuito: Google puede usar
 * lo que se le envía para mejorar sus productos (mat lo aceptó en la Fase 0).
 *
 * Se le manda la frase y la charla en curso. Lo que JARVIS recuerda del señor solo se manda si
 * también se activa «compartir la memoria». Si falla (sin internet, límite diario…), se usa Gemma.
 * La clave se guarda cifrada (Android Keystore) y nunca va al registro.
 */
object Gemini {
    const val CLAVE = "gemini"
    /** Modelos gratuitos, en orden de preferencia (los rápidos primero). */
    val MODELOS = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-2.5-flash-lite")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun activo(ctx: Context) = prefs(ctx).getBoolean("gemini", false) && Claves.hay(ctx, CLAVE)
    fun activar(ctx: Context, si: Boolean) = prefs(ctx).edit().putBoolean("gemini", si).apply()
    fun quiereActivo(ctx: Context) = prefs(ctx).getBoolean("gemini", false)
    fun compartirMemoria(ctx: Context) = prefs(ctx).getBoolean("gemini_memoria", false)
    fun setCompartirMemoria(ctx: Context, si: Boolean) = prefs(ctx).edit().putBoolean("gemini_memoria", si).apply()

    fun conInternet(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val c = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Historial de la conversación en curso (se borra con cada «Jarvis»). */
    private val historial = mutableListOf<Pair<String, String>>()
    @Volatile var ultimoModelo = ""; private set
    /** Modelos que respondieron 404 (ya no existen): no se vuelven a probar hasta reiniciar la app. */
    private val inexistentes = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    /** Momento del último fallo: si falló hace poco, conviene tener Gemma cargado de antemano. */
    @Volatile var ultimoFallo = 0L; private set
    fun fallaReciente() = System.currentTimeMillis() - ultimoFallo < 30 * 60_000L
    /** Tiempo total máximo que se espera a Gemini antes de pasar a Gemma. */
    private const val PLAZO_MS = 6_000L
    fun nuevaCharla() = synchronized(historial) { historial.clear() }

    /**
     * Devuelve el texto crudo (JSON) de Gemini, o lanza IOException. Llamar fuera del hilo principal.
     */
    fun pensar(ctx: Context, sistema: String, texto: String): String {
        val clave = Claves.leer(ctx, CLAVE) ?: throw IOException("sin clave")
        val contenidos = JSONArray()
        synchronized(historial) {
            historial.takeLast(6).forEach { (u, m) ->
                contenidos.put(turno("user", u)); contenidos.put(turno("model", m))
            }
        }
        contenidos.put(turno("user", texto))
        val cuerpo = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sistema))))
            .put("contents", contenidos)
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.6))
        var ultimoError: Exception? = null
        val limite = System.currentTimeMillis() + PLAZO_MS
        for (modelo in MODELOS) {
            if (modelo in inexistentes) continue
            val queda = limite - System.currentTimeMillis()
            if (queda < 1_500) break
            try {
                val r = post("https://generativelanguage.googleapis.com/v1beta/models/$modelo:generateContent", clave, cuerpo.toString(), queda.toInt())
                val partes = JSONObject(r).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                val salida = (0 until partes.length()).map { partes.getJSONObject(it) }
                    .filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }.trim()
                if (salida.isEmpty()) throw IOException("respuesta vacía")
                ultimoModelo = modelo
                synchronized(historial) { historial += texto to salida }
                return salida
            } catch (e: Codigo) {
                ultimoError = e
                if (e.codigo == 404) inexistentes += modelo
                // 404: ese modelo ya no existe; 429: se terminó la cuota gratuita de ese modelo → probar el siguiente.
                if (e.codigo != 404 && e.codigo != 429 && e.codigo != 503) { ultimoFallo = System.currentTimeMillis(); throw e }
            } catch (e: IOException) {
                // Sin respuesta a tiempo: no se insiste con otro modelo, se pasa a Gemma.
                ultimoFallo = System.currentTimeMillis(); throw e
            }
        }
        ultimoFallo = System.currentTimeMillis()
        throw ultimoError ?: IOException("sin respuesta a tiempo")
    }

    /** Texto libre, sin historial ni formato JSON (corregir un dictado, resumir la pantalla). */
    fun redactar(ctx: Context, instruccion: String, texto: String, plazoMs: Long = 20_000): String {
        val clave = Claves.leer(ctx, CLAVE) ?: throw IOException("sin clave")
        val cuerpo = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruccion))))
            .put("contents", JSONArray().put(turno("user", texto)))
            .put("generationConfig", JSONObject().put("temperature", 0.2)).toString()
        val limite = System.currentTimeMillis() + plazoMs
        var error: IOException = IOException("sin respuesta a tiempo")
        for (modelo in MODELOS) {
            if (modelo in inexistentes) continue
            val queda = limite - System.currentTimeMillis()
            if (queda < 1_500) break
            try {
                val partes = JSONObject(post("https://generativelanguage.googleapis.com/v1beta/models/$modelo:generateContent", clave, cuerpo, queda.toInt()))
                    .optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: throw IOException("respuesta vacía")
                return (0 until partes.length()).map { partes.getJSONObject(it) }.filter { !it.optBoolean("thought") }
                    .joinToString("") { it.optString("text") }.trim().ifEmpty { throw IOException("respuesta vacía") }
            } catch (e: Codigo) {
                error = e
                if (e.codigo == 404) inexistentes += modelo
                if (e.codigo != 404 && e.codigo != 429 && e.codigo != 503) throw e
            }
        }
        throw error
    }

    class Codigo(val codigo: Int) : IOException("HTTP $codigo")

    private fun turno(rol: String, texto: String) =
        JSONObject().put("role", rol).put("parts", JSONArray().put(JSONObject().put("text", texto)))

    private fun post(url: String, clave: String, cuerpo: String, plazo: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = minOf(3000, plazo); c.readTimeout = plazo
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("x-goog-api-key", clave)
        try {
            c.outputStream.use { it.write(cuerpo.toByteArray()) }
            if (c.responseCode != 200) throw Codigo(c.responseCode)
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }
}
