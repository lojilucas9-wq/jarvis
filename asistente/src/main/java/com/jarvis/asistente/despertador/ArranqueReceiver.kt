package com.jarvis.asistente.despertador

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.asistente.servicio.Vigia
import com.jarvis.asistente.util.Registro

/**
 * Avisos del sistema (reinicio, actualización de JARVIS, cambio de hora): reprograma alarmas y
 * recordatorios. Solo acepta esos avisos protegidos, que únicamente puede enviar Android.
 */
class ArranqueReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val accion = intent.action ?: return
        if (accion !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) return
        val n = Despertador.reprogramar(ctx)
        com.jarvis.asistente.rutinas.Rutinas.reprogramar(ctx)
        val vencidos = Recordatorios.reprogramar(ctx)
        Registro.anotar(ctx, "Despertador", "Reprogramadas $n alarmas y ${Recordatorios.lista(ctx).size} recordatorios (${accion.substringAfterLast('.')})")
        vencidos.forEach { AlarmaReceiver.avisarRecordatorio(ctx, it, tarde = true) }
        when (accion) {
            Intent.ACTION_BOOT_COMPLETED -> Vigia.revisar(ctx, "reinicio")
            Intent.ACTION_MY_PACKAGE_REPLACED -> Vigia.revisar(ctx, "actualización")
        }
    }
}
