package com.jarvis.asistente.rutinas

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.jarvis.asistente.despertador.AlarmaReceiver
import com.jarvis.asistente.despertador.Despertador
import com.jarvis.asistente.ordenes.Interprete
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/** Cuándo corre: solo si se la piden, todos los días a una hora ([minuto] del día) o al enchufar el cargador. */
enum class Cuando { PEDIDA, HORA, CARGA }

class Rutina(val nombre: String, val pasos: List<String>, val cuando: Cuando, val minuto: Int = 0) {
    fun cuandoTexto() = when (cuando) {
        Cuando.PEDIDA -> "Cuando la pida"
        Cuando.HORA -> "Todos los días a las %d:%02d".format(minuto / 60, minuto % 60)
        Cuando.CARGA -> "Al enchufar el cargador"
    }
}

/** Rutinas creadas por voz. Los pasos se guardan como frases y pasan por el mismo guardián que una orden dicha. */
object Rutinas {
    const val ACCION = "com.jarvis.asistente.RUTINA"
    const val EXTRA_NOMBRE = "rutina"
    private val lock = Any()

    private fun archivo(ctx: Context) = File(ctx.filesDir, "rutinas.json")

    fun lista(ctx: Context): List<Rutina> = synchronized(lock) {
        val f = archivo(ctx)
        if (!f.exists()) return@synchronized emptyList()
        try {
            val a = JSONArray(f.readText())
            (0 until a.length()).map { i ->
                val j = a.getJSONObject(i); val p = j.getJSONArray("pasos")
                Rutina(j.getString("nombre"), (0 until p.length()).map { p.getString(it) }, Cuando.valueOf(j.getString("cuando")), j.optInt("minuto"))
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun guardar(ctx: Context, l: List<Rutina>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("nombre", it.nombre).put("pasos", JSONArray(it.pasos)).put("cuando", it.cuando.name).put("minuto", it.minuto)) }
        val tmp = File(archivo(ctx).path + ".tmp"); tmp.writeText(a.toString()); tmp.renameTo(archivo(ctx))
    }

    private fun clave(n: String) = Interprete.normalizar(n).removePrefix("la ").removePrefix("el ").removePrefix("de ").trim()

    fun buscar(ctx: Context, nombre: String) = lista(ctx).firstOrNull { clave(it.nombre) == clave(nombre) }

    /** Agrega la rutina (reemplaza a la del mismo nombre) y programa su hora. */
    fun agregar(ctx: Context, r: Rutina) = synchronized(lock) {
        buscar(ctx, r.nombre)?.let { quitar(ctx, it.nombre) }
        guardar(ctx, lista(ctx) + r)
        programar(ctx, r)
    }

    fun quitar(ctx: Context, nombre: String): Boolean = synchronized(lock) {
        val r = buscar(ctx, nombre) ?: return@synchronized false
        ctx.getSystemService(AlarmManager::class.java).cancel(intento(ctx, r.nombre))
        guardar(ctx, lista(ctx).filter { it.nombre != r.nombre }); true
    }

    // El nombre va en la acción de datos para que cada rutina tenga su propia alarma.
    private fun intento(ctx: Context, nombre: String) = PendingIntent.getBroadcast(ctx, 910_000,
        Intent(ctx, AlarmaReceiver::class.java).setAction(ACCION).setData(android.net.Uri.fromParts("rutina", nombre, null)).putExtra(EXTRA_NOMBRE, nombre),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun programar(ctx: Context, r: Rutina) {
        if (r.cuando != Cuando.HORA || !Despertador.puedeExacta(ctx)) return
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, r.minuto / 60); set(Calendar.MINUTE, r.minuto % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        ctx.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, c.timeInMillis, intento(ctx, r.nombre))
    }

    fun reprogramar(ctx: Context) = lista(ctx).forEach { programar(ctx, it) }
}
