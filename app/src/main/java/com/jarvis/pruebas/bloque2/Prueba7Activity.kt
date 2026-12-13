package com.jarvis.pruebas.bloque2

import android.app.Activity
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro
import java.util.Locale

/**
 * Prueba 7: WhatsApp.
 *  A) Responder desde la notificación (acción "Responder" de WhatsApp) al chat que elija el usuario, tras confirmar.
 *  B) Chat nuevo: dejar el mensaje escrito en WhatsApp y avisar en voz alta "El mensaje ya está listo para enviar".
 *     El usuario pulsa Enviar en WhatsApp. La app nunca envía por su cuenta en este caso.
 * En el registro no se guardan nombres de chats, números ni textos de mensajes.
 */
class Prueba7Activity : Activity() {
    private val id = "P7"
    private val TEXTO = "Prueba de JARVIS"
    private lateinit var estado: TextView
    private lateinit var lista: LinearLayout
    private lateinit var numero: EditText
    private var elegido: String? = null
    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) { s -> if (s == TextToSpeech.SUCCESS) tts?.language = Locale("es", "AR") }
        val p = Pantalla(this, "Prueba 7 · WhatsApp")
        p.texto("Qué hace: (A) responde «$TEXTO» a un chat que tú elijas, usando el botón \"Responder\" de la notificación " +
            "de WhatsApp. (B) Para un chat nuevo, deja el mensaje escrito en WhatsApp y te avisa en voz alta; tú pulsas Enviar.")
        p.texto("Riesgo: el acceso a notificaciones deja ver TODAS tus notificaciones. Esta app solo mira las de WhatsApp " +
            "y no guarda su texto. Quita el acceso al terminar (botón del final). El riesgo de bloqueo de WhatsApp es muy bajo " +
            "(es la misma acción que pulsas a mano), pero no puedo garantizar que sea cero.", negrita = true)
        estado = p.texto("", tam = 16f, negrita = true)

        p.texto("A. Responder desde la notificación", tam = 18f, negrita = true)
        p.texto("1) Concede el acceso a notificaciones (botón de abajo). 2) Pide a alguien de confianza que te escriba por WhatsApp " +
            "y NO abras el chat. 3) Pulsa \"Actualizar\", elige el chat y confirma.")
        p.boton("Conceder acceso a notificaciones") { abrirAcceso() }
        p.boton("Actualizar lista de chats") { refrescar() }
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.columna.addView(lista)

        p.texto("B. Chat nuevo: dejar el mensaje listo", tam = 18f, negrita = true)
        p.texto("Escribe un número con código de país (ej. 549351…) o déjalo vacío para elegir el contacto en WhatsApp.")
        numero = EditText(this).apply { hint = "Número (opcional)"; inputType = InputType.TYPE_CLASS_PHONE }
        p.columna.addView(numero)
        p.boton("Preparar mensaje en WhatsApp") { prepararNuevo() }

        p.texto("Al terminar", tam = 18f, negrita = true)
        p.boton("Quitar acceso a notificaciones (abre los ajustes)") { abrirAcceso() }
        p.texto("Registro de esta prueba:", negrita = true)
        p.texto(Registro.leer(this, id).ifEmpty { "Nada todavía." }, tam = 12f)
    }

    override fun onResume() { super.onResume(); refrescar() }
    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }

    private fun componente() = ComponentName(this, WhatsAppEscucha::class.java)
    private fun accesoOk() = getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(componente())

    private fun abrirAcceso() {
        val i = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, componente().flattenToString())
        try { startActivity(i) } catch (e: Exception) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    private fun refrescar() {
        estado.text = "Acceso a notificaciones: ${if (accesoOk()) "concedido" else "NO concedido (si no aparece la opción, haz antes la prueba 8)"}\n" +
            "Servicio conectado: ${if (WhatsAppEscucha.conectado) "sí" else "no"} · Notificaciones de WhatsApp vistas: ${WhatsAppEscucha.vistas}"
        lista.removeAllViews()
        val chats = WhatsAppEscucha.chats.values.sortedByDescending { it.hora }
        if (chats.isEmpty()) {
            lista.addView(TextView(this).apply { text = "Todavía no llegó ningún mensaje de WhatsApp con botón \"Responder\"." })
        }
        for (c in chats) {
            val b = Button(this).apply {
                isAllCaps = false
                text = if (elegido == c.titulo) "▶ Confirmar: enviar «$TEXTO» a ${c.titulo}" else "Elegir chat: ${c.titulo}"
                setOnClickListener { if (elegido == c.titulo) responder(c) else { elegido = c.titulo; refrescar() } }
            }
            lista.addView(b)
        }
    }

    private fun responder(c: WhatsAppEscucha.Chat) {
        try {
            val entradas = c.accion.remoteInputs
            val datos = Bundle().apply { for (r in entradas) putCharSequence(r.resultKey, TEXTO) }
            val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            RemoteInput.addResultsToIntent(entradas, intent, datos)
            c.accion.actionIntent.send(this, 0, intent)
            Registro.anotar(this, id, "A: respuesta enviada por la acción \"Responder\" (comprobar en WhatsApp que llegó al chat correcto)")
            estado.text = "Enviado. Comprueba en WhatsApp que llegó «$TEXTO» al chat ${c.titulo} y avísame."
            WhatsAppEscucha.chats.remove(c.titulo); elegido = null
        } catch (e: Exception) {
            Registro.anotar(this, id, "A: ERROR al responder: ${e.javaClass.simpleName}")
            estado.text = "Error al responder: ${e.message}\n(la notificación pudo haber desaparecido: pide otro mensaje)"
        }
    }

    private fun prepararNuevo() {
        val num = numero.text.toString().filter { it.isDigit() }
        try {
            val i = if (num.isNotEmpty())
                Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=" + Uri.encode(TEXTO))).setPackage("com.whatsapp")
            else Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, TEXTO).setPackage("com.whatsapp")
            startActivity(i)
            tts?.speak("El mensaje ya está listo para enviar.", TextToSpeech.QUEUE_FLUSH, null, "listo")
            Registro.anotar(this, id, "B: mensaje preparado en WhatsApp (${if (num.isNotEmpty()) "por número" else "eligiendo contacto"}); falta que el usuario pulse Enviar")
        } catch (e: Exception) {
            Registro.anotar(this, id, "B: ERROR al abrir WhatsApp: ${e.javaClass.simpleName}")
            estado.text = "No se pudo abrir WhatsApp: ${e.message}"
        }
    }
}
