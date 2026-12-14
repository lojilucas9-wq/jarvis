package com.jarvis.asistente.servicio

import android.app.Activity
import android.os.Bundle
import com.jarvis.asistente.util.Registro

/** Pantalla invisible: enciende la escucha y se cierra. La usa el botón de ajustes rápidos. */
class ActivarActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Registro.anotar(this, "Ajustes rápidos", "Encender escucha")
        JarvisService.encender(this)
        finish()
    }
}
