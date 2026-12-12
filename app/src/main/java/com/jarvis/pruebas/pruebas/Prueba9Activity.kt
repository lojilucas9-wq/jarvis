package com.jarvis.pruebas.pruebas

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro
import java.util.Calendar

class Prueba9Activity : Activity() {
    private val id = "P9"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Pantalla(this, "Prueba 9 · Alarmas y temporizador")
        p.texto("Qué hace: pide al reloj de Xiaomi un temporizador de 1 minuto y una alarma dentro de 5 minutos, " +
            "intentando que no se abra la pantalla del reloj. No toca ninguna otra alarma tuya.")
        val estado = p.texto("")

        p.boton("1. Crear temporizador de 1 minuto") {
            val i = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, 60)
                putExtra(AlarmClock.EXTRA_MESSAGE, "Prueba JARVIS")
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            }
            lanzar(i, "temporizador", estado)
        }
        p.boton("2. Crear alarma dentro de 5 minutos") {
            val c = Calendar.getInstance().apply { add(Calendar.MINUTE, 5) }
            val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, c.get(Calendar.HOUR_OF_DAY))
                putExtra(AlarmClock.EXTRA_MINUTES, c.get(Calendar.MINUTE))
                putExtra(AlarmClock.EXTRA_MESSAGE, "Prueba JARVIS")
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            }
            lanzar(i, "alarma", estado)
        }

        p.texto("Cuando termines, marca lo que viste:", negrita = true)
        listOf(
            "Se crearon sin abrir la pantalla del reloj",
            "Se crearon, pero se abrió la pantalla del reloj",
            "No se creó alguno",
            "Sonaron los dos",
            "No sonó alguno",
        ).forEach { r ->
            p.boton(r) { Registro.anotar(this, id, "Observación: $r"); estado.text = "Anotado: $r" }
        }
        p.texto("Al acabar, borra la alarma «Prueba JARVIS» en la app Reloj.")
    }

    private fun lanzar(i: Intent, que: String, estado: android.widget.TextView) {
        try {
            startActivity(i)
            Registro.anotar(this, id, "Petición de $que enviada al reloj")
            estado.text = "Petición de $que enviada. Comprueba la app Reloj."
        } catch (e: Exception) {
            Registro.anotar(this, id, "ERROR al pedir $que: ${e.javaClass.simpleName}: ${e.message}")
            estado.text = "Error: ${e.message}"
        }
    }
}
