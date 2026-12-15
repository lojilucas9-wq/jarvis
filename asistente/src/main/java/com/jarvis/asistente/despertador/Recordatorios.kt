package com.jarvis.asistente.despertador

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Recordatorios por voz («recordame en 20 minutos sacar la ropa»). El texto queda solo en el teléfono
 * (recordatorios.json) y nunca va al registro. A la hora, aparece un aviso y, si la escucha está
 * encendida, JARVIS lo dice en voz alta.
 */
data class Recordatorio(val id: Int, val cuando: Long, val texto: String)

object Recordatorios {
    private val lock = Any()
    const val ACCION = "com.jarvis.asistente.RECORDATORIO"
    const val EXTRA_ID = "recordatorio_id"

    private fun archivo(ctx: Context) = File(ctx.filesDir, "recordatorios.json")

    fun lista(ctx: Context): List<Recordatorio> = synchronized(lock) {
        val f = archivo(ctx)
        if (!f.exists()) return@synchronized emptyList()
        try {
            val a = JSONArray(f.readText())
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Recordatorio(it.getInt("id"), it.getLong("cuando"), it.getString("texto")) } }
                .sortedBy { it.cuando }
        } catch (_: Exception) { emptyList() }
    }

    private fun guardar(ctx: Context, l: List<Recordatorio>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("cuando", it.cuando).put("texto", it.texto)) }
        val tmp = File(archivo(ctx).path + ".tmp"); tmp.writeText(a.toString()); tmp.renameTo(archivo(ctx))
    }

    private fun intento(ctx: Context, id: Int) = PendingIntent.getBroadcast(ctx, 500_000 + id,
        Intent(ctx, AlarmaReceiver::class.java).setAction(ACCION).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun poner(ctx: Context, r: Recordatorio) =
        ctx.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.cuando, intento(ctx, r.id))

    fun crear(ctx: Context, cuando: Long, texto: String): Recordatorio = synchronized(lock) {
        val l = lista(ctx).toMutableList()
        val r = Recordatorio(((l.maxOfOrNull { it.id } ?: 0) + 1) % 400_000, cuando, texto.trim())
        l += r; guardar(ctx, l); poner(ctx, r); r
    }

    fun quitarId(ctx: Context, id: Int) = synchronized(lock) {
        ctx.getSystemService(AlarmManager::class.java).cancel(intento(ctx, id))
        guardar(ctx, lista(ctx).filter { it.id != id })
    }

    fun quitarTodos(ctx: Context): Int = synchronized(lock) {
        val l = lista(ctx)
        l.forEach { ctx.getSystemService(AlarmManager::class.java).cancel(intento(ctx, it.id)) }
        guardar(ctx, emptyList()); l.size
    }

    fun disparado(ctx: Context, id: Int): Recordatorio? = synchronized(lock) {
        val l = lista(ctx)
        val r = l.firstOrNull { it.id == id } ?: return@synchronized null
        guardar(ctx, l - r); r
    }

    /** Tras reiniciar: reprograma los futuros; los que vencieron con el teléfono apagado se avisan ya. */
    fun reprogramar(ctx: Context): List<Recordatorio> = synchronized(lock) {
        val ahora = System.currentTimeMillis()
        val (vencidos, futuros) = lista(ctx).partition { it.cuando <= ahora }
        guardar(ctx, futuros)
        if (Despertador.puedeExacta(ctx)) futuros.forEach { poner(ctx, it) }
        vencidos
    }
}
