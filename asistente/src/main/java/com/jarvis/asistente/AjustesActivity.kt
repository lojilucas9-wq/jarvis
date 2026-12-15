package com.jarvis.asistente

import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.jarvis.asistente.cerebro.Gemini
import com.jarvis.asistente.clima.Clima
import com.jarvis.asistente.util.Claves
import com.jarvis.asistente.despertador.Despertador
import com.jarvis.asistente.util.Pantalla
import com.jarvis.asistente.util.Registro
import kotlin.concurrent.thread

/** Ajustes (etapa 6): ciudad para el clima, sonido del despertador y permisos de alarmas. */
class AjustesActivity : Activity() {
    private lateinit var ciudad: TextView
    private lateinit var sonido: TextView
    private lateinit var permisos: TextView
    private lateinit var gemini: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Pantalla(this, "Ajustes")

        p.texto("Ciudad para el clima", tam = 18f, negrita = true)
        p.texto("Se usa Open-Meteo (gratis, sin cuenta). Solo se envían las coordenadas de esta ciudad; no se usa el GPS.", tam = 13f)
        ciudad = p.texto("")
        val campo = EditText(this).apply { hint = "Ciudad, por ejemplo: Córdoba" }
        p.columna.addView(campo)
        p.boton("Buscar ciudad") { buscarCiudad(campo.text.toString()) }
        p.boton("Probar el clima") {
            thread { val t = try { Clima.hoy(this) ?: "Primero elija una ciudad." } catch (e: Exception) { "Error: ${e.message}" }
                runOnUiThread { Toast.makeText(this, t, Toast.LENGTH_LONG).show() } }
        }

        p.texto("Sonido del despertador", tam = 18f, negrita = true)
        sonido = p.texto("")
        p.boton("Elegir un tono de alarma") {
            startActivityForResult(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Despertador.sonido(this)), ELEGIR_TONO)
        }
        p.boton("Elegir una canción del teléfono") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), ELEGIR_CANCION)
        }
        p.boton("Volver al tono del teléfono") { Despertador.elegirSonido(this, null, null); refrescar() }

        p.texto("Permisos para el despertador", tam = 18f, negrita = true)
        permisos = p.texto("")
        p.boton("Permitir alarmas exactas") {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        p.boton("Permitir pantalla completa (alarma encima del bloqueo)") {
            if (Build.VERSION.SDK_INT >= 34) startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
        }
        p.texto("En HyperOS conviene además: Ajustes de la app → «Inicio automático» activado y Ahorro de batería → «Sin restricciones». " +
            "Así el sistema no cierra a JARVIS y la alarma suena siempre.", tam = 13f)
        p.boton("Abrir los ajustes de la app (inicio automático y batería)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        p.texto("Gemini en la nube (opcional)", tam = 18f, negrita = true)
        p.texto("Apagado por defecto. Si lo activa y hay internet, las preguntas libres las piensa Gemini (sabe más y está al día) " +
            "en vez de Gemma; si falla, sigue Gemma. Usa el plan gratuito de Google: lo que se le envía puede usarse para mejorar " +
            "sus productos. Necesita su propia clave gratuita de aistudio.google.com (menú «Get API key»). " +
            "La clave se guarda cifrada en el teléfono y nunca va al registro.", tam = 13f)
        gemini = p.texto("")
        val campoClave = EditText(this).apply {
            hint = "Pegue aquí su clave de Gemini"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        p.columna.addView(campoClave)
        p.boton("Guardar la clave") {
            val k = campoClave.text.toString().trim()
            if (k.length < 20) { Toast.makeText(this, "Esa clave parece incompleta", Toast.LENGTH_SHORT).show(); return@boton }
            Claves.guardar(this, Gemini.CLAVE, k); campoClave.setText("")
            Registro.anotar(this, "Ajustes", "Clave de Gemini guardada (cifrada)"); refrescar()
        }
        p.boton("Activar / desactivar Gemini") {
            Gemini.activar(this, !Gemini.quiereActivo(this))
            Registro.anotar(this, "Ajustes", "Gemini ${if (Gemini.quiereActivo(this)) "activado" else "desactivado"}"); refrescar()
        }
        p.boton("Compartir con Gemini lo que JARVIS recuerda: sí / no") {
            Gemini.setCompartirMemoria(this, !Gemini.compartirMemoria(this)); refrescar()
        }
        p.boton("Probar Gemini") {
            thread {
                val r = try { Gemini.nuevaCharla(); Gemini.pensar(this, "Responde en español, en una frase, como el mayordomo JARVIS. Formato JSON {\"respuesta\":\"...\"}", "Hola, ¿me escuchas?")
                    .let { "Respondió (${Gemini.ultimoModelo}): $it" } } catch (e: Exception) { "Error: ${e.message}" }
                runOnUiThread { Toast.makeText(this, r, Toast.LENGTH_LONG).show() }
            }
        }
        p.boton("Borrar la clave de Gemini") { Claves.borrarTodas(this); Gemini.activar(this, false); refrescar() }

        p.texto("Probar", tam = 18f, negrita = true)
        p.boton("Probar la alarma en 1 minuto") {
            if (!Despertador.puedeExacta(this)) { Toast.makeText(this, "Falta el permiso de alarmas exactas", Toast.LENGTH_LONG).show(); return@boton }
            Despertador.programarEn(this, System.currentTimeMillis() + 60_000)
            Registro.anotar(this, "Despertador", "Alarma de prueba en 1 minuto")
            Toast.makeText(this, "Alarma en 1 minuto. Puede bloquear el teléfono.", Toast.LENGTH_LONG).show()
        }
        refrescar()
    }

    override fun onResume() { super.onResume(); refrescar() }

    private fun refrescar() {
        ciudad.text = Clima.lugar(this)?.let { "Ciudad elegida: ${it.nombre} (${it.detalle})" } ?: "Todavía no eligió ciudad."
        sonido.text = "Sonido: ${Despertador.nombreSonido(this)}"
        val exacta = getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        val completa = if (Build.VERSION.SDK_INT >= 34) getSystemService(NotificationManager::class.java).canUseFullScreenIntent() else true
        val sobre = Settings.canDrawOverlays(this)
        gemini.text = "Gemini: ${if (Gemini.quiereActivo(this)) "ACTIVADO" else "apagado"} · Clave: ${if (Claves.hay(this, Gemini.CLAVE)) "guardada" else "falta"}" +
            " · Compartir memoria: ${if (Gemini.compartirMemoria(this)) "sí" else "no"}"
        permisos.text = "Alarmas exactas: ${si(exacta)} · Pantalla completa: ${si(completa)} · Mostrar sobre otras apps: ${si(sobre)}"
    }

    private fun si(b: Boolean) = if (b) "concedido" else "falta"

    private fun buscarCiudad(nombre: String) {
        if (nombre.isBlank()) return
        thread {
            val r = try { Clima.buscar(nombre) } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "No se pudo buscar (¿hay internet?)", Toast.LENGTH_LONG).show() }; return@thread
            }
            runOnUiThread {
                if (r.isEmpty()) { Toast.makeText(this, "No encontré esa ciudad", Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                AlertDialog.Builder(this).setTitle("Elija su ciudad")
                    .setItems(r.map { "${it.nombre} — ${it.detalle}" }.toTypedArray()) { _, i ->
                        Clima.guardar(this, r[i]); Registro.anotar(this, "Ajustes", "Ciudad para el clima elegida"); refrescar()
                    }.show()
            }
        }
    }

    @Deprecated("Activity simple: se usa la API clásica")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            ELEGIR_TONO -> {
                val uri: Uri? = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                val nombre = uri?.let { try { RingtoneManager.getRingtone(this, it)?.getTitle(this) } catch (_: Exception) { null } } ?: "Tono elegido"
                Despertador.elegirSonido(this, uri, nombre)
            }
            ELEGIR_CANCION -> {
                val uri = data.data ?: return
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                var nombre = "Canción elegida"
                try { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) nombre = c.getString(0) } } catch (_: Exception) {}
                Despertador.elegirSonido(this, uri, nombre)
            }
        }
        Registro.anotar(this, "Ajustes", "Sonido del despertador cambiado")
        refrescar()
    }

    companion object { private const val ELEGIR_TONO = 1; private const val ELEGIR_CANCION = 2 }
}
