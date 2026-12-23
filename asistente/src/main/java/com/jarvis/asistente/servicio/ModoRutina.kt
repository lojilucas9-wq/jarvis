package com.jarvis.asistente.servicio

import com.jarvis.asistente.ordenes.Cadena
import com.jarvis.asistente.ordenes.Interprete
import com.jarvis.asistente.ordenes.Orden
import com.jarvis.asistente.rutinas.Cuando
import com.jarvis.asistente.rutinas.Rutina
import com.jarvis.asistente.rutinas.Rutinas
import com.jarvis.asistente.util.Registro
import kotlin.concurrent.thread

/** Crea una rutina conversando: los pasos de a uno, «listo», y cuándo hacerla. */
class ModoRutina(private val a: Anfitrion, private val nombre: String) {
    private val pasos = ArrayList<String>()
    private var preguntandoCuando = false
    private var silencios = 0

    fun empezar() = decirYSeguir("¿Qué hago en la rutina $nombre, señor? Dígame los pasos de a uno, y al final diga listo.")

    private fun decirYSeguir(t: String) = thread(name = "jarvis-rutina") {
        try { a.decir(t) } catch (_: Exception) {}
        a.handler.post { escuchar() }
    }

    private fun escuchar() {
        if (!a.vivo()) return
        a.escuchar(largo = false) { texto ->
            if (!a.vivo()) return@escuchar
            if (texto.isNullOrBlank()) {
                if (++silencios > 5) a.terminar("Lo dejamos para otro momento, señor. No guardé la rutina.") else a.handler.postDelayed({ escuchar() }, 400)
                return@escuchar
            }
            silencios = 0
            val t = Interprete.normalizar(texto)
            if (t in setOf("cancela", "cancelar", "cancelalo", "olvidalo", "dejalo")) { a.terminar("Como diga, señor. No guardé nada."); return@escuchar }
            if (preguntandoCuando) cuando(t) else paso(texto, t)
        }
    }

    private fun paso(texto: String, t: String) {
        if (t in setOf("listo", "eso es todo", "nada mas", "ya esta", "es todo", "terminar", "termine")) {
            if (pasos.isEmpty()) { decirYSeguir("Todavía no me dijo ningún paso, señor."); return }
            preguntandoCuando = true
            decirYSeguir("¿Cuándo la hago, señor? Diga una hora, al cargar, o cuando la pida.")
            return
        }
        val partes = Cadena.partir(texto) ?: listOf(texto)
        if (partes.any { !Cadena.sirveEnRutina(Interprete.interpretar(it)) }) { decirYSeguir("Eso no lo puedo poner en una rutina, señor. ¿Otro paso?"); return }
        pasos += partes
        decirYSeguir("Anotado. ¿Qué más?")
    }

    private fun cuando(t: String) {
        val hora = Interprete.horaDe(t)
        val r = when {
            hora != null -> Rutina(nombre, pasos, Cuando.HORA, hora.first * 60 + hora.second)
            Regex("\\b(?:carg|enchuf)").containsMatchIn(t) -> Rutina(nombre, pasos, Cuando.CARGA)
            Regex("\\b(?:pida|pido|diga|digo|avise|quiera|nunca|ninguna)\\b").containsMatchIn(t) -> Rutina(nombre, pasos, Cuando.PEDIDA)
            else -> { decirYSeguir("No le entendí, señor. Diga, por ejemplo: a las diez de la noche, al cargar, o cuando la pida."); return }
        }
        Rutinas.agregar(a.ctx, r)
        Registro.anotar(a.ctx, "Rutinas", "Creada: ${pasos.size} pasos, ${r.cuando}")
        a.terminar("Rutina $nombre guardada, señor. ${r.cuandoTexto()}.")
    }
}
