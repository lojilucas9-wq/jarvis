package com.jarvis.pruebas.bloque2

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Prueba 7: escucha SOLO las notificaciones de WhatsApp. Guarda en memoria (no en disco) el nombre del chat
 * y su acción "Responder"; nunca guarda el texto de los mensajes. Las demás notificaciones se ignoran.
 */
class WhatsAppEscucha : NotificationListenerService() {

    data class Chat(val titulo: String, val accion: Notification.Action, val hora: Long)

    companion object {
        val PAQUETES = setOf("com.whatsapp", "com.whatsapp.w4b")
        val chats = java.util.concurrent.ConcurrentHashMap<String, Chat>()
        @Volatile var conectado = false
        @Volatile var vistas = 0
    }

    override fun onListenerConnected() { conectado = true }
    override fun onListenerDisconnected() { conectado = false }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in PAQUETES) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        val titulo = (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString() ?: return
        val responder = n.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true } ?: return
        vistas++
        chats[titulo] = Chat(titulo, responder, System.currentTimeMillis())
    }
}
