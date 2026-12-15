package com.jarvis.asistente.despertador

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import com.jarvis.asistente.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/**
 * Alarmas propias de JARVIS (etapa 6). Se programan con la alarma exacta de Android (la misma que
 * usa el Reloj: muestra el ícono arriba y suena aunque el teléfono esté en reposo). Como son de
 * JARVIS, se pueden listar y quitar por voz. Quedan en alarmas.json, solo en el teléfono.
 * [respaldo]: la que JARVIS deja sola 10 minutos después de despertarlo.
 */
data class Alarma(val id: Int, val cuando: Long, val respaldo: Boolean = false, val pospuesta: Boolean = false) {
    val hora get() = Calendar.getInstance().apply { timeInMillis = cuando }.get(Calendar.HOUR_OF_DAY)
    val minuto get() = Calendar.getInstance().apply { timeInMillis = cuando }.get(Calendar.MINUTE)
}

object Despertador {
    private val lock = Any()
    const val EXTRA_ID = "alarma_id"
    const val ACCION_SONAR = "com.jarvis.asistente.ALARMA"
    const val RESPALDO_MS = 10 * 60_000L

    private fun archivo(ctx: Context) = File(ctx.filesDir, "alarmas.json")

    fun lista(ctx: Context): List<Alarma> = synchronized(lock) {
        val f = archivo(ctx)
        if (!f.exists()) return@synchronized emptyList()
        try {
            val a = JSONArray(f.readText())
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Alarma(o.getInt("id"), o.getLong("cuando"), o.optBoolean("respaldo"), o.optBoolean("pospuesta"))
            }.sortedBy { it.cuando }
        } catch (_: Exception) { emptyList() }
    }

    private fun guardar(ctx: Context, l: List<Alarma>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("cuando", it.cuando).put("respaldo", it.respaldo).put("pospuesta", it.pospuesta)) }
        val tmp = File(archivo(ctx).path + ".tmp"); tmp.writeText(a.toString()); tmp.renameTo(archivo(ctx))
    }

    fun puedeExacta(ctx: Context) = ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Próxima vez que el reloj marque h:m (hoy si todavía no pasó, si no mañana). */
    fun proxima(h: Int, m: Int): Long {
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis <= System.currentTimeMillis() + 5_000) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun programar(ctx: Context, h: Int, m: Int): Alarma = programarEn(ctx, proxima(h, m))

    fun programarEn(ctx: Context, cuando: Long, respaldo: Boolean = false, pospuesta: Boolean = false): Alarma = synchronized(lock) {
        val l = lista(ctx).filter { it.cuando != cuando }.toMutableList()
        val id = ((l.maxOfOrNull { it.id } ?: 0) + 1).let { if (it > 100_000) 1 else it }
        val a = Alarma(id, cuando, respaldo, pospuesta)
        l += a
        guardar(ctx, l)
        poner(ctx, a)
        a
    }

    private fun intento(ctx: Context, id: Int) = PendingIntent.getBroadcast(ctx, id,
        Intent(ctx, AlarmaReceiver::class.java).setAction(ACCION_SONAR).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun poner(ctx: Context, a: Alarma) {
        val mostrar = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(a.cuando, mostrar), intento(ctx, a.id))
    }

    private fun sacar(ctx: Context, a: Alarma) = ctx.getSystemService(AlarmManager::class.java).cancel(intento(ctx, a.id))

    /** Quita alarmas: a la hora dada, o la próxima si no se dice hora; [todas] quita todas. Devuelve cuántas. */
    fun quitar(ctx: Context, h: Int?, m: Int?, todas: Boolean = false): Int = synchronized(lock) {
        val l = lista(ctx)
        val fuera = when {
            todas -> l
            h != null -> l.filter { it.hora == h && it.minuto == (m ?: it.minuto) }
            else -> l.take(1)
        }
        fuera.forEach { sacar(ctx, it) }
        guardar(ctx, l - fuera.toSet())
        fuera.size
    }

    /** Quita una alarma por su número (desde la pantalla de alarmas). */
    fun quitarId(ctx: Context, id: Int) = synchronized(lock) {
        val l = lista(ctx)
        l.filter { it.id == id }.forEach { sacar(ctx, it) }
        guardar(ctx, l.filter { it.id != id })
    }

    /** La alarma sonó: se saca de la lista y se devuelve. */
    fun disparada(ctx: Context, id: Int): Alarma? = synchronized(lock) {
        val l = lista(ctx)
        val a = l.firstOrNull { it.id == id } ?: return@synchronized null
        guardar(ctx, l - a)
        a
    }

    /** Después de reiniciar o actualizar: vuelve a programar las futuras y descarta las vencidas. */
    fun reprogramar(ctx: Context): Int = synchronized(lock) {
        val ahora = System.currentTimeMillis()
        val l = lista(ctx).filter { it.cuando > ahora }
        guardar(ctx, l)
        if (puedeExacta(ctx)) l.forEach { poner(ctx, it) }
        l.size
    }

    // ---------- Sonido ----------
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    fun sonido(ctx: Context): Uri =
        prefs(ctx).getString("sonido", null)?.let { Uri.parse(it) }
            ?: RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

    fun nombreSonido(ctx: Context): String = prefs(ctx).getString("sonido_nombre", null) ?: "Tono de alarma del teléfono"

    fun elegirSonido(ctx: Context, uri: Uri?, nombre: String?) {
        val e = prefs(ctx).edit()
        if (uri == null) e.remove("sonido").remove("sonido_nombre") else e.putString("sonido", uri.toString()).putString("sonido_nombre", nombre)
        e.apply()
    }
}
