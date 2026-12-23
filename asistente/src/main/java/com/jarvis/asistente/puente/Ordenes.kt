package com.jarvis.asistente.puente

import android.app.KeyguardManager
import android.content.Context
import com.jarvis.asistente.cerebro.Cerebro
import com.jarvis.asistente.cerebro.Gemini
import com.jarvis.asistente.ordenes.Acciones
import com.jarvis.asistente.ordenes.Interprete
import com.jarvis.asistente.ordenes.Orden
import com.jarvis.asistente.ordenes.Riesgo
import com.jarvis.asistente.util.Registro

/**
 * Órdenes escritas desde la página de la computadora. Mismo guardián que por voz, y además:
 * nada de riesgo alto (llamar, WhatsApp, enviar imágenes) y nada que mande cosas desde el teléfono a otro lado.
 */
object Ordenes {
    fun desdeLaPc(ctx: Context, texto: String): String {
        if (texto.isBlank()) return ""
        var o = Interprete.interpretar(texto)
        val bloqueado = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (o is Orden.Desconocida && (Cerebro.disponible(ctx) || Gemini.activo(ctx))) o = Cerebro.pensar(ctx, texto, bloqueado)
        Registro.anotar(ctx, "Computadora", "Orden escrita desde la computadora: ${o.tipo}")
        if (o.riesgo == Riesgo.ALTO || o is Orden.MandarAPc || o is Orden.Foto || o is Orden.Gestos || o is Orden.Computadora ||
            o is com.jarvis.asistente.ordenes.OrdenCelular)
            return "Eso solo lo hago por voz, señor."
        if (o is Orden.Apagar || o is Orden.Despedida || o is Orden.Cancelar) return "A sus órdenes, señor."
        return Acciones.ejecutar(ctx, o).ifEmpty { "Hecho, señor." }
    }
}
