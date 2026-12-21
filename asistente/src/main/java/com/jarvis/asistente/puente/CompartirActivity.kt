package com.jarvis.asistente.puente

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import kotlin.concurrent.thread

/** «Compartir → JARVIS a la computadora» desde cualquier app: textos, fotos o archivos. */
class CompartirActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        if (Puente.emparejados(this) == 0) {
            Toast.makeText(this, "Primero empareje la computadora: JARVIS › Ajustes › Computadora.", Toast.LENGTH_LONG).show()
            finish(); return
        }
        if (!Puente.encendido && !Puente.encender(this)) {
            Toast.makeText(this, "No se pudo abrir la conexión con la computadora.", Toast.LENGTH_LONG).show()
            finish(); return
        }
        val uris: List<Uri> = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            else -> emptyList()
        }
        val texto = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val app = applicationContext
        thread {
            var n = 0
            if (uris.isEmpty() && !texto.isNullOrBlank()) { Puente.enviarTexto(texto); n = 1 }
            uris.forEach { u -> if (try { Puente.enviarArchivo(app, u, null) } catch (_: Exception) { false }) n++ }
            runOnUiThread {
                Toast.makeText(app, if (n == 0) "No se pudo enviar." else if (Puente.pcConectada()) "Enviado a la computadora." else "Listo: llegará cuando abra la página en la computadora.", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }
}
