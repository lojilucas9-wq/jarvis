package com.jarvis.pruebas

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.jarvis.pruebas.pruebas.Prueba1Activity
import com.jarvis.pruebas.pruebas.Prueba2Activity
import com.jarvis.pruebas.pruebas.Prueba3Activity
import com.jarvis.pruebas.pruebas.Prueba4Activity
import com.jarvis.pruebas.pruebas.Prueba6Activity
import com.jarvis.pruebas.pruebas.Prueba9Activity
import com.jarvis.pruebas.pruebas.GrabarMuestrasActivity
import com.jarvis.pruebas.bloque2.Prueba5Activity
import com.jarvis.pruebas.bloque2.Prueba7Activity
import com.jarvis.pruebas.bloque2.Prueba8Activity
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dibujar()
    }

    private fun dibujar() {
        val p = Pantalla(this, "JARVIS Pruebas")
        p.texto("Haz las pruebas en este orden. Cada una explica qué hace antes de empezar. " +
            "Los resultados se guardan solo en este teléfono.")
        p.boton("Prueba 9 · Alarmas y temporizador") { abrir(Prueba9Activity::class.java) }
        p.boton("Prueba 2 · JARVIS como asistente predeterminado") { abrir(Prueba2Activity::class.java) }
        p.boton("Prueba 4 · Voz a texto en español sin Internet") { abrir(Prueba4Activity::class.java) }
        p.boton("Prueba 3 · Precisión de la palabra clave") { abrir(Prueba3Activity::class.java) }
        p.boton("Prueba 3 (opcional) · Grabar mis muestras de «Jarvis»") { abrir(GrabarMuestrasActivity::class.java) }
        p.boton("Prueba 1 · Escucha con pantalla apagada") { abrir(Prueba1Activity::class.java) }
        p.boton("Prueba 6 · IA dentro del teléfono") { abrir(Prueba6Activity::class.java) }

        p.texto("Bloque 2 (en este orden)", tam = 18f, negrita = true)
        if (BuildConfig.FLAVOR == "completa") {
            p.boton("Prueba 8 · Ajustes restringidos y SMS") { abrir(Prueba8Activity::class.java) }
            p.boton("Prueba 7 · WhatsApp") { abrir(Prueba7Activity::class.java) }
        } else {
            p.texto("Las pruebas 8 y 7 están en la versión «completa» del APK (pide permisos de SMS y notificaciones, " +
                "que Google Play Protect puede bloquear al instalar).", tam = 13f)
        }
        p.boton("Prueba 5 · Voces candidatas") { abrir(Prueba5Activity::class.java) }

        p.texto("Resultados", tam = 18f, negrita = true)
        p.boton("Compartir todos los resultados") {
            val txt = Registro.leer(this).ifEmpty { "Sin resultados todavía." }
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Resultados JARVIS Pruebas")
                putExtra(Intent.EXTRA_TEXT, txt)
            }
            startActivity(Intent.createChooser(i, "Compartir resultados"))
        }
        p.boton("Borrar resultados") { Registro.borrar(this); dibujar() }
        p.texto(Registro.leer(this).ifEmpty { "Sin resultados todavía." }, tam = 12f)
        p.texto("Versión ${packageManager.getPackageInfo(packageName, 0).versionName}", tam = 12f)
    }

    private fun abrir(c: Class<*>) = startActivity(Intent(this, c))

    override fun onResume() {
        super.onResume()
        dibujar()
    }
}
