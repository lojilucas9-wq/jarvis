package com.jarvis.pruebas.bloque2

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro

/**
 * Prueba 8: ¿deja HyperOS dar permisos "restringidos" (SMS y acceso a notificaciones) a una app instalada por APK?
 * El texto del SMS solo se muestra en pantalla; en el registro se anota únicamente si se pudo leer.
 */
class Prueba8Activity : Activity() {
    private val id = "P8"
    private lateinit var estado: TextView
    private lateinit var sms: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Pantalla(this, "Prueba 8 · Ajustes restringidos y SMS")
        p.texto("Qué hace: comprueba si el teléfono deja dar a esta app (instalada por APK) el permiso de leer SMS " +
            "y el acceso a notificaciones, que Android trata como \"ajustes restringidos\". No envía ningún SMS.")
        p.texto("Riesgo: \"Permitir ajustes restringidos\" quita una protección de Android, solo para esta app. " +
            "Con el permiso de SMS la app podría leer códigos del banco: esta app no guarda ni envía su texto. " +
            "Al terminar puedes quitar el permiso con el último botón.", negrita = true)
        estado = p.texto("", tam = 16f, negrita = true)

        p.boton("1. Pedir permiso para leer SMS") {
            Registro.anotar(this, id, "Pidiendo permiso READ_SMS")
            requestPermissions(arrayOf(Manifest.permission.READ_SMS), 8)
        }
        p.texto("Si el teléfono dice \"Ajuste restringido\" o no muestra la ventana: pulsa el botón 2, toca ⋮ (arriba a la derecha) " +
            "> \"Permitir ajustes restringidos\", confirma, vuelve aquí y repite el botón 1.")
        p.boton("2. Abrir la información de la app (para \"Permitir ajustes restringidos\")") {
            Registro.anotar(this, id, "Abriendo información de la app")
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        p.boton("3. Leer el último SMS recibido (solo se muestra aquí)") { leerSms() }
        sms = p.texto("", tam = 14f)
        p.boton("4. Abrir el acceso a notificaciones (lo usa la prueba 7)") {
            Registro.anotar(this, id, "Abriendo acceso a notificaciones")
            val i = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, componente().flattenToString())
            try { startActivity(i) } catch (e: Exception) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        p.boton("5. Al terminar: quitar el permiso de SMS") {
            revokeSelfPermissionOnKill(Manifest.permission.READ_SMS)
            Registro.anotar(this, id, "Permiso de SMS marcado para quitarse al cerrar la app")
            estado.text = "El permiso de SMS se quitará cuando la app se cierre del todo (deslízala fuera de recientes)."
        }
        p.texto("Registro de esta prueba:", negrita = true)
        p.texto(Registro.leer(this, id).ifEmpty { "Nada todavía." }, tam = 12f)
    }

    private fun componente() = ComponentName(this, WhatsAppEscucha::class.java)

    override fun onResume() {
        super.onResume()
        val smsOk = checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        val notifOk = getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(componente())
        estado.text = "Permiso de SMS: ${if (smsOk) "concedido" else "no concedido"}\n" +
            "Acceso a notificaciones: ${if (notifOk) "concedido" else "no concedido"}"
        Registro.anotar(this, id, "Estado: SMS=${smsOk}, notificaciones=${notifOk}")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        Registro.anotar(this, id, "Resultado READ_SMS: ${if (ok) "CONCEDIDO" else "DENEGADO o bloqueado"}")
        onResume()
    }

    private fun leerSms() {
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            sms.text = "Primero concede el permiso (botón 1)."; return
        }
        try {
            contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "date", "body"),
                null, null, "date DESC")?.use { c ->
                if (!c.moveToFirst()) {
                    sms.text = "No hay SMS en la bandeja de entrada."
                    Registro.anotar(this, id, "Lectura de SMS OK (bandeja vacía)")
                    return
                }
                val de = c.getString(0) ?: "?"
                val fecha = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ROOT).format(java.util.Date(c.getLong(1)))
                val cuerpo = c.getString(2) ?: ""
                sms.text = "Último SMS ($fecha, de …${de.takeLast(3)}):\n$cuerpo\n\n(Este texto no se guarda.)"
                Registro.anotar(this, id, "Lectura de SMS OK (${cuerpo.length} caracteres; el texto no se guarda)")
            } ?: run { sms.text = "El sistema no devolvió nada." }
        } catch (e: Exception) {
            sms.text = "Error al leer: ${e.message}"
            Registro.anotar(this, id, "Lectura de SMS ERROR: ${e.javaClass.simpleName}")
        }
    }
}
