package com.jarvis.asistente.servicio

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.PowerManager
import com.jarvis.asistente.clima.Clima
import com.jarvis.asistente.ordenes.Frases
import com.jarvis.asistente.util.Registro
import java.util.Calendar
import kotlin.concurrent.thread

/**
 * Personalidad: JARVIS comenta por su cuenta en algunos momentos (madrugada, batería baja, cargador,
 * primer desbloqueo del día con el clima, dos horas seguidas de pantalla). Reglas:
 *  - solo con la escucha encendida y libre (no en conversación ni en pausa);
 *  - nunca con «no molestar» ni en modo noche, ni con música o una llamada en curso;
 *  - como mucho [MAX_DIA] comentarios por día; se apaga en Ajustes > Personalidad.
 * El registro anota solo qué tipo de comentario hizo.
 */
class Comentarios(private val ctx: Context, private val handler: Handler, private val puedeHablar: () -> Boolean,
                  private val hablar: (List<String>) -> Unit) {
    private val parte = "Personalidad"
    private val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
    private var pantallaDesde = 0L
    private var registrado = false

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_USER_PRESENT -> { if (pantallaDesde == 0L) pantallaDesde = System.currentTimeMillis(); alDesbloquear() }
                Intent.ACTION_SCREEN_OFF -> pantallaDesde = 0L
                Intent.ACTION_POWER_CONNECTED -> alCargar()
                Intent.ACTION_BATTERY_CHANGED -> alCambiarBateria(i)
            }
        }
    }

    private val revisarPantalla = object : Runnable {
        override fun run() {
            val desde = pantallaDesde
            if (desde > 0 && System.currentTimeMillis() - desde >= DOS_HORAS) {
                if (decir("pantalla larga", listOf(Frases.una(Frases.PANTALLA_LARGA)))) pantallaDesde = System.currentTimeMillis()
            }
            handler.postDelayed(this, 10 * 60_000L)
        }
    }

    fun iniciar() {
        if (registrado) return
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ctx.registerReceiver(receptor, f, Context.RECEIVER_NOT_EXPORTED)
        registrado = true
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (pm.isInteractive && !ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked) pantallaDesde = System.currentTimeMillis()
        handler.postDelayed(revisarPantalla, 10 * 60_000L)
    }

    fun detener() {
        if (registrado) try { ctx.unregisterReceiver(receptor) } catch (_: Exception) {}
        registrado = false
        handler.removeCallbacks(revisarPantalla)
    }

    private fun hoy(): Int { val c = Calendar.getInstance(); return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR) }

    private fun alDesbloquear() {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (h in 1..4) {
            // «Noche» = el día en que empezó (a la 1 de la mañana sigue siendo la noche anterior).
            if (p.getInt("com_noche", 0) == hoy()) return
            if (decir("madrugada", listOf(Frases.una(Frases.TARDE)))) p.edit().putInt("com_noche", hoy()).apply()
            return
        }
        if (h in 5..11 && p.getInt("com_saludo", 0) != hoy()) {
            if (!puede()) return
            p.edit().putInt("com_saludo", hoy()).apply()
            thread(name = "jarvis-primer-saludo") {
                val clima = if (Clima.lugar(ctx) != null) try { Clima.hoy(ctx) } catch (_: Exception) { null } else null
                handler.post { decir("primer desbloqueo${if (clima != null) " con clima" else ""}", listOfNotNull(Frases.una(Frases.PRIMER_DESBLOQUEO), clima)) }
            }
        }
    }

    private fun alCargar() {
        val ahora = System.currentTimeMillis()
        if (ahora - p.getLong("com_carga", 0L) < 3 * 60 * 60_000L) return
        if (decir("cargador", listOf(Frases.una(Frases.CARGANDO)))) p.edit().putLong("com_carga", ahora).apply()
    }

    private fun alCambiarBateria(i: Intent) {
        val nivel = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val escala = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val enchufado = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (nivel < 0) return
        val pct = nivel * 100 / escala
        if (enchufado || pct > 20) { if (p.getBoolean("com_bateria", false)) p.edit().putBoolean("com_bateria", false).apply(); return }
        if (pct <= 15 && !p.getBoolean("com_bateria", false)) {
            if (decir("batería baja", listOf(Frases.una(Frases.BATERIA_BAJA)))) p.edit().putBoolean("com_bateria", true).apply()
        }
    }

    /** ¿Se puede hablar ahora sin molestar? */
    private fun puede(): Boolean {
        if (!activos(ctx) || !puedeHablar()) return false
        if (p.getBoolean("noche_dnd", false)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return false
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am.isMusicActive || (am.mode != AudioManager.MODE_NORMAL && !com.jarvis.asistente.voz.Auricular.abierto)) return false
        if (p.getInt("com_dia", 0) != hoy()) p.edit().putInt("com_dia", hoy()).putInt("com_n", 0).apply()
        return p.getInt("com_n", 0) < MAX_DIA
    }

    private fun decir(tipo: String, frases: List<String>): Boolean {
        if (frases.isEmpty() || !puede()) return false
        p.edit().putInt("com_n", p.getInt("com_n", 0) + 1).apply()
        Registro.anotar(ctx, parte, "Comentario: $tipo")
        hablar(frases)
        return true
    }

    companion object {
        const val MAX_DIA = 5
        private const val DOS_HORAS = 2 * 60 * 60_000L
        fun activos(ctx: Context) = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).getBoolean("comentarios", true)
        fun setActivos(ctx: Context, si: Boolean) = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit().putBoolean("comentarios", si).apply()
        /** La rutina de despertar ya saludó: no repetir el saludo del primer desbloqueo. */
        fun yaSaludo(ctx: Context) {
            val c = Calendar.getInstance()
            ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit()
                .putInt("com_saludo", c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)).apply()
        }
    }
}
