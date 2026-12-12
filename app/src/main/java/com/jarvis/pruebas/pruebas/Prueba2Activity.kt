package com.jarvis.pruebas.pruebas

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro

class Prueba2Activity : Activity() {
    private val id = "P2"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dibujar()
    }

    override fun onResume() {
        super.onResume()
        dibujar()
    }

    private fun dibujar() {
        val p = Pantalla(this, "Prueba 2 · Asistente predeterminado")
        val rm = getSystemService(RoleManager::class.java)
        val disponible = rm?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) == true
        val esAsistente = rm?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        p.texto("Qué hace: comprueba si HyperOS deja elegir a JARVIS Pruebas como asistente digital, " +
            "y si se abre con la pulsación larga del botón, también con el teléfono bloqueado.")
        p.texto("Mientras JARVIS sea el asistente, Gemini o Google Assistant no se abrirán con el botón. " +
            "Para volver atrás, elige Google en el mismo menú.")
        p.texto("Estado ahora: " + if (esAsistente) "JARVIS ES el asistente" else "JARVIS NO es el asistente",
            negrita = true)
        if (!disponible) p.texto("Aviso: el sistema dice que el rol de asistente no está disponible.")

        p.boton("1. Abrir ajustes de apps predeterminadas") {
            Registro.anotar(this, id, "Abriendo ajustes. Rol disponible=$disponible, asistente=$esAsistente")
            abrirAjustes()
        }
        p.texto("2. Elige «Asistente digital» → «JARVIS Pruebas». Vuelve aquí y comprueba que el estado cambia.")
        p.texto("3. Mantén pulsado el botón de encendido (o el gesto de asistente). Debe aparecer un panel azul.")
        p.texto("4. Bloquea el teléfono y repítelo.")

        p.texto("Marca lo que viste:", negrita = true)
        listOf(
            "JARVIS aparece en la lista de asistentes",
            "JARVIS NO aparece en la lista",
            "Se abre con pulsación larga, desbloqueado",
            "Se abre con pulsación larga, bloqueado",
            "No se abre con la pulsación larga",
            "Ya volví a poner a Google como asistente",
        ).forEach { r -> p.boton(r) { Registro.anotar(this, id, "Observación: $r") ; dibujar() } }

        p.texto("Registro de esta prueba:", negrita = true)
        p.texto(Registro.leer(this, id).ifEmpty { "Nada todavía." }, tam = 12f)
    }

    private fun abrirAjustes() {
        val intentos = listOf(
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (i in intentos) {
            try { startActivity(i); return } catch (_: Exception) {}
        }
    }
}
