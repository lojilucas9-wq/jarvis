package com.jarvis.asistente.clima

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

/**
 * Clima con Open-Meteo: gratis, sin cuenta ni clave. Solo se envían las coordenadas de la ciudad
 * elegida en los ajustes (no se usa el GPS ni el permiso de ubicación).
 */
object Clima {
    data class Lugar(val nombre: String, val detalle: String, val lat: Double, val lon: Double)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    fun lugar(ctx: Context): Lugar? {
        val p = prefs(ctx)
        val n = p.getString("ciudad", null) ?: return null
        return Lugar(n, p.getString("ciudad_detalle", "") ?: "", p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble())
    }

    fun guardar(ctx: Context, l: Lugar) = prefs(ctx).edit().putString("ciudad", l.nombre).putString("ciudad_detalle", l.detalle)
        .putFloat("lat", l.lat.toFloat()).putFloat("lon", l.lon.toFloat()).apply()

    private fun pedir(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().readText())
        } finally { c.disconnect() }
    }

    /** Busca ciudades por nombre (para los ajustes). Llamar fuera del hilo principal. */
    fun buscar(nombre: String): List<Lugar> {
        val j = pedir("https://geocoding-api.open-meteo.com/v1/search?count=6&language=es&format=json&name=" +
            URLEncoder.encode(nombre.trim(), "UTF-8"))
        val r = j.optJSONArray("results") ?: return emptyList()
        return (0 until r.length()).map { i ->
            val o = r.getJSONObject(i)
            Lugar(o.getString("name"), listOfNotNull(o.optString("admin1").takeIf { it.isNotEmpty() }, o.optString("country").takeIf { it.isNotEmpty() }).joinToString(", "),
                o.getDouble("latitude"), o.getDouble("longitude"))
        }
    }

    /** Frase lista para decir, o null si no hay ciudad o internet. Llamar fuera del hilo principal. */
    fun hoy(ctx: Context): String? {
        val l = lugar(ctx) ?: return null
        val j = pedir("https://api.open-meteo.com/v1/forecast?latitude=${l.lat}&longitude=${l.lon}" +
            "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code" +
            "&timezone=auto&forecast_days=1")
        val cur = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        val ahora = cur.getDouble("temperature_2m").roundToInt()
        val max = d.getJSONArray("temperature_2m_max").getDouble(0).roundToInt()
        val min = d.getJSONArray("temperature_2m_min").getDouble(0).roundToInt()
        val lluvia = d.getJSONArray("precipitation_probability_max").optInt(0, -1)
        val cielo = descripcion(cur.getInt("weather_code"))
        val sb = StringBuilder("En ${l.nombre} hay ${grados(ahora)} y $cielo. Hoy, máxima de $max y mínima de $min")
        when {
            lluvia >= 60 -> sb.append(", con $lluvia por ciento de probabilidad de lluvia: le sugiero llevar paraguas, señor.")
            lluvia >= 25 -> sb.append(", y $lluvia por ciento de probabilidad de lluvia.")
            else -> sb.append(". No se espera lluvia.")
        }
        if (max >= 35) sb.append(" Hará mucho calor; no olvide hidratarse.")
        if (min <= 3) sb.append(" Hará frío; abríguese bien.")
        return sb.toString()
    }

    private fun grados(n: Int) = if (n == 1 || n == -1) "$n grado" else "$n grados"

    /** Códigos WMO que usa Open-Meteo. */
    private fun descripcion(c: Int) = when (c) {
        0 -> "está despejado"
        1 -> "está mayormente despejado"
        2 -> "está parcialmente nublado"
        3 -> "está nublado"
        45, 48 -> "hay niebla"
        51, 53, 55, 56, 57 -> "hay llovizna"
        61, 63, 66 -> "está lloviendo"
        65, 67 -> "llueve fuerte"
        71, 73, 75, 77 -> "está nevando"
        80, 81 -> "hay chaparrones"
        82 -> "hay chaparrones fuertes"
        85, 86 -> "hay nevadas"
        95 -> "hay tormenta"
        96, 99 -> "hay tormenta con granizo"
        else -> "el cielo está variable"
    }
}
