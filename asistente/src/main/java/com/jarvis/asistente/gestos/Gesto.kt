package com.jarvis.asistente.gestos

import kotlin.math.hypot

/**
 * Reconoce «agarrar» (palma abierta y enseguida puño) y «soltar» (volver a abrir la mano) a partir de los
 * 21 puntos de la mano que da MediaPipe (x, y normalizados).
 */
class Gesto {
    enum class Evento { AGARRAR, SOLTAR, VENCIDO }

    private var sosteniendo = false
    private var ultimaAbierta = 0L
    private var abiertaSeguidas = 0
    private var desde = 0L

    fun dedos(p: List<FloatArray>): Int {
        fun d(a: Int, b: Int) = hypot((p[a][0] - p[b][0]).toDouble(), (p[a][1] - p[b][1]).toDouble())
        var n = 0
        for ((punta, medio) in listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18)) if (d(punta, 0) > d(medio, 0) * 1.12) n++
        if (d(4, 17) > d(3, 17) * 1.1) n++
        return n
    }

    /** Un cuadro de la cámara; [puntos] = null si no hay mano. Devuelve el evento, si ocurrió. */
    fun paso(puntos: List<FloatArray>?, ahora: Long): Evento? {
        if (sosteniendo && ahora - desde > 20_000) { sosteniendo = false; ultimaAbierta = 0; return Evento.VENCIDO }
        if (puntos == null || puntos.size < 21) { abiertaSeguidas = 0; return null }
        val n = dedos(puntos)
        val abierta = n >= 4
        val puno = n <= 1
        abiertaSeguidas = if (abierta) abiertaSeguidas + 1 else 0
        if (!sosteniendo) {
            if (abierta) ultimaAbierta = ahora
            else if (puno && ahora - ultimaAbierta < 900) { sosteniendo = true; desde = ahora; return Evento.AGARRAR }
        } else if (abiertaSeguidas >= 3) {
            sosteniendo = false; ultimaAbierta = 0; abiertaSeguidas = 0
            return Evento.SOLTAR
        }
        return null
    }
}
