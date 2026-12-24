package com.jarvis.asistente.voz

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Separa lo que se dice del silencio, bloque por bloque (80 ms). Compara con el ruido del lugar en vez de con un
 * volumen fijo, así también toma una voz baja o lejana.
 */
class CortaVoz {
    private var ruido = -1f
    /** Volumen del último bloque (0 a 32767). */
    var nivel = 0f; private set
    private val antes = Recorte(4)
    private var dicho = Recorte(MAX_BLOQUES)
    private var hablando = false
    private var conVoz = 0
    private var callado = 0

    fun reiniciar() { hablando = false; conVoz = 0; callado = 0; dicho = Recorte(MAX_BLOQUES) }

    /**
     * Agrega un bloque. Devuelve lo dicho cuando hubo al menos [minVoz] bloques con voz (y no más de [maxVoz])
     * seguidos de [silencio] bloques callados; si fue más corto o más largo, lo descarta y sigue esperando.
     */
    fun agregar(bloque: ShortArray, minVoz: Int, maxVoz: Int, silencio: Int): ShortArray? {
        var s = 0.0
        for (v in bloque) s += v.toDouble() * v
        nivel = sqrt(s / bloque.size).toFloat()
        // Baja rápido hasta el ruido real y sube muy despacio, para no tomar la voz como ruido.
        ruido = when {
            ruido < 0 -> nivel.coerceAtMost(RUIDO_INICIAL_MAX)
            nivel < ruido -> (ruido + nivel) / 2
            else -> (ruido * 1.02f + 0.1f).coerceAtMost(nivel)
        }
        // Una vez que empezó a hablar alcanza con menos: los finales de palabra son más bajos.
        val voz = if (hablando) nivel > max(ruido * 2f, NIVEL_MINIMO / 2) else nivel > max(ruido * 3f, NIVEL_MINIMO)
        if (!hablando) {
            if (!voz) { antes.agregar(bloque); return null }
            hablando = true
            for (b in antes.bloquesGuardados()) dicho.agregar(b)
            antes.vaciar()
        }
        dicho.agregar(bloque)
        if (voz) { conVoz++; callado = 0; return null }
        if (++callado < silencio) return null
        val r = if (conVoz in minVoz..maxVoz) dicho.audio() else null
        reiniciar()
        return r
    }

    companion object {
        private const val MAX_BLOQUES = 190 // ~15 s
        private const val NIVEL_MINIMO = 40f // −58 dBFS
        private const val RUIDO_INICIAL_MAX = 150f
    }
}
