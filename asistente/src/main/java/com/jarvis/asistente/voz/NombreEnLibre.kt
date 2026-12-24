package com.jarvis.asistente.voz

import kotlin.math.sqrt

/**
 * Busca «Jarvis» con el detector mientras el reconocedor escucha sin que haga falta decirlo (escucha continua).
 * El reconocedor suele escribir mal el nombre («Harvey», «ya vis») y entonces la frase se ignoraba.
 *  - «Jarvis» y silencio: avisa por [alLlamar] con el audio, para contestar «Sí, señor».
 *  - «Jarvis, subí el volumen»: deja terminar la frase y marca [nombrado].
 */
class NombreEnLibre(private val detector: Detector, private val alLlamar: (ShortArray) -> Unit) : (ShortArray) -> Unit {
    @Volatile var nombrado = false; private set
    private val reciente = Recorte()
    private val niveles = ArrayDeque<Float>()
    private var desde = -1
    private var pico = 0f
    private var sigueHablando = 0
    private var palabra: ShortArray? = null

    override fun invoke(bloque: ShortArray) {
        if (nombrado) return
        reciente.agregar(bloque)
        var s = 0.0
        for (v in bloque) s += v.toDouble() * v
        val nivel = sqrt(s / bloque.size).toFloat()
        niveles.addLast(nivel)
        while (niveles.size > 10) niveles.removeFirst()
        val puntaje = synchronized(detector) { detector.procesar(bloque) }
        if (desde < 0) {
            if (puntaje >= Detector.UMBRAL) { desde = 0; pico = niveles.max(); sigueHablando = 0 }
            return
        }
        desde++
        if (desde == COLA) palabra = reciente.audio()
        if (desde > COLA && nivel > pico * 0.2f) sigueHablando++
        if (desde < ESPERA) return
        nombrado = true
        if (sigueHablando <= 2) palabra?.let(alLlamar)
    }

    private companion object {
        const val COLA = 2
        const val ESPERA = 10 // 800 ms para ver si sigue hablando
    }
}
