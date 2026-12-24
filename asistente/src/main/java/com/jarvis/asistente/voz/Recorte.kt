package com.jarvis.asistente.voz

import kotlin.math.max
import kotlin.math.sqrt

/** Audio reciente (16 kHz) para saber quién dijo «Jarvis». Solo vive en memoria y se pisa a sí mismo. */
class Recorte(private val bloques: Int = 20) {
    private val cola = ArrayDeque<ShortArray>()

    fun agregar(bloque: ShortArray) {
        cola.addLast(bloque.copyOf())
        while (cola.size > bloques) cola.removeFirst()
    }

    fun bloquesGuardados(): List<ShortArray> = cola.toList()
    fun vaciar() = cola.clear()

    fun audio(): ShortArray {
        val r = ShortArray(cola.sumOf { it.size })
        var p = 0
        for (b in cola) { b.copyInto(r, p); p += b.size }
        return r
    }

    companion object {
        const val FREC = 16_000
        private const val CUADRO = 160 // 10 ms
        private const val MARGEN = 5   // 50 ms a cada lado de la voz

        /** Deja solo los tramos con voz: saca los silencios de los bordes y las pausas de adentro. */
        fun soloVoz(a: ShortArray): FloatArray {
            val n = a.size / CUADRO
            if (n == 0) return FloatArray(0)
            val e = FloatArray(n) { i ->
                var s = 0.0
                for (j in i * CUADRO until (i + 1) * CUADRO) { val v = a[j] / 32768.0; s += v * v }
                sqrt(s / CUADRO).toFloat()
            }
            val pico = e.max()
            // Piso de ruido: con ruido parejo de fondo, solo cuenta lo que sobresale con claridad.
            val piso = e.sortedArray()[n / 10]
            val umbral = max(max(pico * 0.06f, minOf(piso * 2f, pico * 0.3f)), 1e-3f)
            val voz = BooleanArray(n)
            for (i in 0 until n) if (e[i] > umbral)
                for (j in max(0, i - MARGEN)..minOf(n - 1, i + MARGEN)) voz[j] = true
            val r = FloatArray(voz.count { it } * CUADRO)
            var p = 0
            for (i in 0 until n) if (voz[i]) for (j in i * CUADRO until (i + 1) * CUADRO) r[p++] = a[j] / 32768f
            return r
        }
    }
}
