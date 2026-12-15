package com.jarvis.asistente.servicio

import android.app.Activity
import android.os.Bundle
import com.jarvis.asistente.util.Registro

/** Pantalla invisible: enciende la escucha y se cierra. La usan el botón de ajustes rápidos y el aviso del vigía. */
class ActivarActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Registro.anotar(this, "Escucha", "Encender (ajustes rápidos o aviso)")
        JarvisService.encender(this)
        finish()
    }
}
