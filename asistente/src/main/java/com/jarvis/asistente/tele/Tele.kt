package com.jarvis.asistente.tele

import android.content.Context
import android.hardware.ConsumerIrManager

/**
 * Control del televisor Philips por el infrarrojo del teléfono (el POCO X7 Pro trae emisor IR).
 * Philips usa sus protocolos propios: RC6 (televisores de los últimos años) y RC5 (los más viejos).
 * Se prueba RC6 primero; en Ajustes se puede cambiar a RC5 si el televisor no responde.
 * No hay confirmación del televisor: el infrarrojo solo emite, nunca sabe si la tele lo recibió.
 */
object Tele {
    enum class Tecla(val rc6: Int, val rc5: Int) {
        // Códigos RC6 de los controles Philips actuales (Flipper-IRDB: 7956, OLED806, PUT6103). En RC5 no hay
        // teclas de Netflix/YouTube/flechas estándar: se mandan igual por si el televisor las entiende.
        ENCENDER(0x0C, 12), VOL_MAS(0x10, 16), VOL_MENOS(0x11, 17), SILENCIO(0x0D, 13),
        CANAL_MAS(0x20, 32), CANAL_MENOS(0x21, 33), FUENTE(0x38, 56), ATRAS(0x0A, 10), OK(0x5C, 87),
        ARRIBA(0x58, 80), ABAJO(0x59, 81), IZQUIERDA(0x5A, 85), DERECHA(0x5B, 86), INICIO(0x54, 82),
        NETFLIX(0x76, 0x76), YOUTUBE(0x79, 0x79),
    }

    private const val FRECUENCIA = 36_000
    private var toggle = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun protocolo(ctx: Context) = prefs(ctx).getString("tele_protocolo", "RC6") ?: "RC6"
    fun setProtocolo(ctx: Context, p: String) = prefs(ctx).edit().putString("tele_protocolo", p).apply()

    fun hayEmisor(ctx: Context): Boolean =
        (ctx.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager)?.hasIrEmitter() == true

    /** Envía una tecla [veces] veces (cada vez es una pulsación distinta). */
    /** ¿Se usó la tele por voz o con botón en los últimos 30 minutos? (para mandarle «subí el volumen» sin decir «tele»). */
    fun usadaReciente(ctx: Context) = System.currentTimeMillis() - prefs(ctx).getLong("tele_ultima", 0) < 30 * 60_000L

    fun enviar(ctx: Context, tecla: Tecla, veces: Int = 1) {
        prefs(ctx).edit().putLong("tele_ultima", System.currentTimeMillis()).apply()
        // Encender/apagar: los Philips ignoran un solo cuadro (evita apagados por reflejos); el control real
        // repite el cuadro mientras se aprieta. Se mantiene «apretado» ~0,5 s. Las demás teclas van dos veces
        // (mismo bit de alternancia = una sola pulsación) para que un cuadro perdido no haga fallar la orden.
        val repetir = if (tecla == Tecla.ENCENDER) 5 else 2
        repeat(veces.coerceIn(1, 60)) { i ->
            if (i > 0) Thread.sleep(if (veces > 10) 120 else 250)
            pulsar(ctx, if (protocolo(ctx) == "RC5") tecla.rc5 else tecla.rc6, repetir)
        }
    }

    /** Volumen en [nivel]: baja a cero (50 toques rápidos) y sube [nivel] toques. Tarda unos segundos. */
    fun volumen(ctx: Context, nivel: Int) {
        enviar(ctx, Tecla.VOL_MENOS, 60)
        Thread.sleep(300)
        if (nivel > 0) enviar(ctx, Tecla.VOL_MAS, nivel)
    }

    /** «canal 13» → 1, 3. */
    fun canal(ctx: Context, numero: Int) {
        numero.toString().forEachIndexed { i, d ->
            if (i > 0) Thread.sleep(350)
            pulsar(ctx, d.digitToInt()) // las cifras 0–9 tienen el mismo código en RC5 y RC6
        }
    }

    /** Una pulsación; con [repetir] > 1 se envía el mismo cuadro (mismo bit de alternancia) como tecla sostenida. */
    private fun pulsar(ctx: Context, comando: Int, repetir: Int = 1) {
        val ir = ctx.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
            ?: throw IllegalStateException("sin infrarrojo")
        if (!ir.hasIrEmitter()) throw IllegalStateException("sin emisor infrarrojo")
        toggle = !toggle
        val esRc5 = protocolo(ctx) == "RC5"
        val cuadro = if (esRc5) rc5(0, comando, toggle) else rc6(0, comando, toggle)
        // Período de repetición del control original: RC6 ≈ 107 ms, RC5 ≈ 114 ms (el resto se rellena apagado).
        val periodo = if (esRc5) 113_778 else 106_667
        val dur = cuadro.sum()
        val patron = if (repetir <= 1) cuadro else IntArray(cuadro.size * repetir) { i ->
            val v = cuadro[i % cuadro.size]
            if (i % cuadro.size == cuadro.size - 1) v + maxOf(0, periodo - dur) else v
        }
        ir.transmit(FRECUENCIA, patron)
    }

    /** Arma la lista de duraciones (µs) alternando encendido/apagado, empezando encendido. */
    private class Armador {
        private val niveles = mutableListOf<Pair<Boolean, Int>>()
        fun add(on: Boolean, us: Int) {
            if (niveles.isNotEmpty() && niveles.last().first == on) niveles[niveles.size - 1] = on to niveles.last().second + us
            else niveles += on to us
        }
        fun patron(finalApagado: Int): IntArray {
            while (niveles.isNotEmpty() && !niveles.first().first) niveles.removeAt(0)
            if (niveles.isNotEmpty() && niveles.last().first) niveles += false to finalApagado
            return niveles.map { it.second }.toIntArray()
        }
    }

    /** RC6 modo 0: cabecera 6T+2T, bit de inicio, 3 bits de modo, bit de alternancia doble, 8 de dirección, 8 de comando. */
    fun rc6(direccion: Int, comando: Int, alterna: Boolean): IntArray {
        val t = 444
        val a = Armador()
        a.add(true, 6 * t); a.add(false, 2 * t)
        fun bit(v: Boolean, ancho: Int = 1) { if (v) { a.add(true, t * ancho); a.add(false, t * ancho) } else { a.add(false, t * ancho); a.add(true, t * ancho) } }
        bit(true)
        repeat(3) { bit(false) }
        bit(alterna, 2)
        for (i in 7 downTo 0) bit((direccion shr i) and 1 == 1)
        for (i in 7 downTo 0) bit((comando shr i) and 1 == 1)
        return a.patron(6 * t + 20_000)
    }

    /** RC5: 2 bits de inicio, alternancia, 5 de dirección, 6 de comando (Manchester, 889 µs). */
    fun rc5(direccion: Int, comando: Int, alterna: Boolean): IntArray {
        val t = 889
        val a = Armador()
        fun bit(v: Boolean) { if (v) { a.add(false, t); a.add(true, t) } else { a.add(true, t); a.add(false, t) } }
        bit(true)
        bit(comando < 64) // segundo bit de inicio: 1 para comandos 0–63
        bit(alterna)
        for (i in 4 downTo 0) bit((direccion shr i) and 1 == 1)
        for (i in 5 downTo 0) bit((comando shr i) and 1 == 1)
        return a.patron(90_000)
    }
}
