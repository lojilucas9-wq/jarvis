package com.jarvis.asistente

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import com.jarvis.asistente.contactos.Contactos
import android.widget.TextView
import com.jarvis.asistente.modelos.Modelos
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.util.Pantalla
import com.jarvis.asistente.util.Registro
import com.jarvis.asistente.voz.Habla
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val descargando = AtomicBoolean(false)
    private lateinit var estadoEscucha: TextView
    private lateinit var botonEscucha: Button
    private lateinit var estadoPermisos: TextView
    private val estadoModelo = HashMap<Modelos.Modelo, TextView>()
    private lateinit var registro: TextView
    private lateinit var ultima: TextView
    private lateinit var cuenta: TextView
    private lateinit var listaApodos: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Pantalla(this, "JARVIS")

        // Contador guardado: sirve para comprobar que una actualización conserva los datos.
        val prefs = getSharedPreferences("jarvis", MODE_PRIVATE)
        val aperturas = prefs.getInt("aperturas", 0) + 1
        prefs.edit().putInt("aperturas", aperturas).apply()
        val primera = prefs.getString("primera_version", null) ?: BuildConfig.VERSION_NAME.also {
            prefs.edit().putString("primera_version", it).apply()
        }
        p.texto("Versión ${BuildConfig.VERSION_NAME} · firma ${huellaFirma()}", tam = 13f)
        p.texto("Abriste JARVIS $aperturas ${if (aperturas == 1) "vez" else "veces"}. Instalado por primera vez como versión $primera.", tam = 13f)

        p.boton("⚙ Ajustes: ciudad, sonido del despertador y permisos de alarma") {
            startActivity(Intent(this, AjustesActivity::class.java))
        }

        p.texto("Permisos", tam = 18f, negrita = true)
        estadoPermisos = p.texto("")
        p.boton("Dar permisos de micrófono y notificaciones") { pedirPermisos() }
        p.texto("Para abrir apps, alarmas y temporizadores con la app cerrada, Android pide dos permisos más:", tam = 13f)
        p.boton("Permitir «Mostrar sobre otras apps»") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        p.boton("HyperOS: permitir ventanas emergentes en segundo plano") { abrirPermisosHyperOs() }
        p.texto("Para llamar y preparar WhatsApp (etapa 5). JARVIS siempre pregunta antes y espera su «sí»:", tam = 13f)
        p.boton("Dar permisos de contactos y llamadas") {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 2)
        }

        p.texto("Apodos", tam = 18f, negrita = true)
        p.texto("Si un contacto está guardado con otro nombre, dele un apodo («mamá», «el jefe»). Se guardan solo en el teléfono.", tam = 13f)
        listaApodos = p.texto("")
        p.boton("Agregar apodo") {
            try { startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI), ELEGIR_CONTACTO) }
            catch (e: Exception) { Toast.makeText(this, "No se pudo abrir la agenda", Toast.LENGTH_SHORT).show() }
        }
        p.boton("Borrar un apodo") { borrarApodo() }

        p.texto("Escucha", tam = 18f, negrita = true)
        estadoEscucha = p.texto("")
        botonEscucha = p.boton("") {
            if (JarvisService.activo) JarvisService.apagar(this, "desde la app")
            else if (!tienePermiso(Manifest.permission.RECORD_AUDIO)) pedirPermisos()
            else JarvisService.encender(this)
            ui.postDelayed({ refrescar() }, 400)
        }
        p.texto("También podés encenderla desde los ajustes rápidos: bajá la cortina dos veces, tocá el lápiz " +
            "y arrastrá el botón «JARVIS». Después de reiniciar el teléfono hay que encenderla de nuevo " +
            "(Android no deja abrir el micrófono solo al arrancar).", tam = 13f)

        p.texto("Prueba de la etapa 6", tam = 18f, negrita = true)
        p.texto("Antes: en Ajustes elija su ciudad y el sonido, y dé los permisos de alarmas exactas y pantalla completa. " +
            "Mantenga su alarma de Xiaomi de respaldo hasta que confiemos en esta.", tam = 13f)
        p.texto(listOf("Ajustes → «Probar la alarma en 1 minuto», bloquee el teléfono y espere",
            "Al sonar: Detener → Dave saluda → responda «buenos días, Jarvis» → le dice el clima",
            "Después: «¿qué alarmas tengo?» (debe estar la de respaldo) → «quitá la alarma»",
            "«Despertame a las 7» → «¿qué alarmas tengo?» → «quitá la alarma de las 7»",
            "Posponer: otra alarma de prueba y tocar «Posponer 10 minutos»",
            "«¿Cómo está el clima?»", "«Recordame en 2 minutos sacar la ropa» (espere el aviso)",
            "«Recordame mañana a las 9 llamar al médico» → «¿qué recordatorios tengo?» → «borrá los recordatorios»",
            "«Avisame en 1 minuto» (temporizador del Reloj)", "Una alarma real para mañana, con el teléfono bloqueado toda la noche")
            .mapIndexed { i, f -> "${i + 1}. $f" }.joinToString("\n"), tam = 14f)
        cuenta = p.texto("")
        ultima = p.texto("", negrita = true)
        p.boton("✓ Funcionó") { marcar(true) }
        p.boton("✗ No funcionó") { marcar(false) }
        p.boton("Probar la voz") {
            thread { val v = Habla.decir(this, "Hola, soy Jarvis. Así suena mi voz."); Registro.anotar(this, "Voz", "Prueba de voz con $v") }
        }

        p.texto("Modelos", tam = 18f, negrita = true)
        p.texto("Se descargan una vez y solo con Wi-Fi.", tam = 13f)
        Modelos.Modelo.entries.forEach { m ->
            p.texto("${m.titulo} (${m.tamano}, se usa desde la ${m.etapa})", negrita = true)
            estadoModelo[m] = p.texto("")
            p.boton("Descargar") { descargar(m) }
            p.boton("Borrar") {
                if (descargando.get()) return@boton
                Modelos.borrar(this, m); Registro.anotar(this, "Modelos", "Borrado: ${m.name}"); refrescar()
            }
        }

        p.texto("Registro", tam = 18f, negrita = true)
        p.texto("Solo anota qué pasó, nunca audio ni contenido privado.", tam = 13f)
        p.boton("Compartir registro") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, encabezado() + Registro.leer(this)), "Compartir registro"))
        }
        p.boton("Borrar registro") { Registro.borrar(this); refrescar() }
        registro = p.texto("", tam = 12f)

        Registro.anotar(this, "App", "Abierta (versión ${BuildConfig.VERSION_NAME}, apertura $aperturas)")
    }

    override fun onResume() {
        super.onResume()
        JarvisService.alCambiar = { ui.post { refrescar() } }
        refrescar()
    }

    override fun onPause() {
        JarvisService.alCambiar = null
        super.onPause()
    }

    private fun encabezado() = "JARVIS ${BuildConfig.VERSION_NAME} · firma ${huellaFirma()}\n"

    private fun refrescar() {
        mostrarApodos()
        val mic = tienePermiso(Manifest.permission.RECORD_AUDIO)
        val notif = tienePermiso(Manifest.permission.POST_NOTIFICATIONS)
        val sobre = Settings.canDrawOverlays(this)
        estadoPermisos.text = "Micrófono: ${if (mic) "concedido" else "falta"} · Notificaciones: ${if (notif) "concedido" else "falta"}" +
            " · Mostrar sobre otras apps: ${if (sobre) "concedido" else "falta"}" +
            " · Contactos: ${if (tienePermiso(Manifest.permission.READ_CONTACTS)) "concedido" else "falta"}" +
            " · Llamadas: ${if (tienePermiso(Manifest.permission.CALL_PHONE)) "concedido" else "falta"}"
        estadoEscucha.text = when {
            !JarvisService.activo -> "Apagada."
            JarvisService.microfonoPausado -> "Encendida, micrófono en pausa."
            else -> "Escuchando. Audio recibido: ${JarvisService.bloques * 80 / 1000} s (se descarta al instante)."
        }
        botonEscucha.text = if (JarvisService.activo) "Apagar escucha" else "Encender escucha"
        if (!descargando.get()) Modelos.Modelo.entries.forEach { m ->
            estadoModelo[m]?.text = if (Modelos.instalado(this, m)) "Descargado (${Modelos.ocupaMb(this, m)} MB)."
                else "No descargado. Espacio libre: ${Modelos.espacioLibreMb(this) / 1000} GB."
        }
        val prefs = getSharedPreferences("jarvis", MODE_PRIVATE)
        cuenta.text = "Detecciones de «Jarvis»: ${JarvisService.detecciones} · órdenes entendidas: " +
            "${JarvisService.frasesEntendidas} · sin entender: ${JarvisService.fallos}\n" +
            "Etapa 6: ${prefs.getInt("bien6", 0)} bien, ${prefs.getInt("mal6", 0)} mal"
        ultima.text = when {
            JarvisService.enConversacion -> "En conversación: hablale sin decir «Jarvis». Para terminar: «gracias» o «eso es todo»."
            JarvisService.atendiendo -> "Escuchando tu orden…"
            JarvisService.ultimaFrase != null -> "Última orden: «${JarvisService.ultimaFrase}» → ${JarvisService.ultimaAccion ?: "?"}"
            else -> ""
        }
        registro.text = Registro.leer(this).lines().takeLast(40).joinToString("\n")
    }

    private fun marcar(bien: Boolean) {
        val prefs = getSharedPreferences("jarvis", MODE_PRIVATE)
        val k = if (bien) "bien6" else "mal6"
        val n = prefs.getInt(k, 0) + 1
        prefs.edit().putInt(k, n).apply()
        Registro.anotar(this, "Etapa 6", "Orden «${JarvisService.ultimaAccion ?: "?"}» marcada como ${if (bien) "funcionó" else "NO funcionó"} (total $k: $n)")
        refrescar()
    }

    private fun descargar(m: Modelos.Modelo) {
        val tv = estadoModelo[m] ?: return
        if (Modelos.instalado(this, m)) { tv.text = "Ya está descargado."; return }
        if (!Modelos.conWifi(this)) { tv.text = "Conectate a una red Wi-Fi para descargarlo."; return }
        if (!descargando.compareAndSet(false, true)) { tv.text = "Esperá a que termine la otra descarga."; return }
        Registro.anotar(this, "Modelos", "Descarga iniciada: ${m.name}")
        thread(name = "jarvis-descarga") {
            try {
                Modelos.descargar(this, m, progreso = { s -> ui.post { tv.text = s } },
                    alReintentar = { n, motivo -> Registro.anotar(this, "Modelos", "Corte en ${m.name} (intento $n): $motivo; se retoma") })
                Registro.anotar(this, "Modelos", "Descarga completa: ${m.name} (${Modelos.ocupaMb(this, m)} MB)")
            } catch (e: Exception) {
                Registro.anotar(this, "Modelos", "ERROR en la descarga de ${m.name}: ${e.message}")
                ui.post { tv.text = "Error: ${e.message}. Podés reintentar." }
            } finally {
                descargando.set(false)
                ui.post { refrescar() }
            }
        }
    }

    /** HyperOS tiene su propio permiso «Ventanas emergentes en segundo plano»; si no existe esa pantalla, se abren los datos de la app. */
    private fun abrirPermisosHyperOs() {
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", packageName)
        try { startActivity(miui) } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        Registro.anotar(this, "Permisos", "Abierta la pantalla de permisos de HyperOS")
    }

    private fun mostrarApodos() {
        val a = Contactos.apodos(this)
        listaApodos.text = if (a.isEmpty()) "Sin apodos todavía." else a.entries.sortedBy { it.key }.joinToString("\n") { "«${it.key}» → ${it.value.second}" }
    }

    @Deprecated("Activity simple: se usa la API clásica")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != ELEGIR_CONTACTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        var id = -1L; var nombre = ""
        try {
            contentResolver.query(uri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { c ->
                if (c.moveToFirst()) { id = c.getLong(0); nombre = c.getString(1) ?: "" }
            }
        } catch (_: Exception) {}
        if (id < 0) { Toast.makeText(this, "No se pudo leer el contacto", Toast.LENGTH_SHORT).show(); return }
        val campo = EditText(this).apply { hint = "Apodo, por ejemplo: mamá" }
        AlertDialog.Builder(this).setTitle("Apodo para $nombre").setView(campo)
            .setPositiveButton("Guardar") { _, _ ->
                val apodo = campo.text.toString().trim()
                if (apodo.isNotEmpty()) {
                    Contactos.guardarApodo(this, apodo, id, nombre)
                    Registro.anotar(this, "Apodos", "Apodo agregado (total: ${Contactos.apodos(this).size})")
                    mostrarApodos()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun borrarApodo() {
        val claves = Contactos.apodos(this).keys.sorted()
        if (claves.isEmpty()) { Toast.makeText(this, "No hay apodos", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Borrar apodo").setItems(claves.toTypedArray()) { _, i ->
            Contactos.borrarApodo(this, claves[i]); mostrarApodos()
        }.show()
    }

    private fun tienePermiso(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun pedirPermisos() = requestPermissions(
        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permissions.forEachIndexed { i, s ->
            Registro.anotar(this, "Permisos", "${s.substringAfterLast('.')}: " +
                if (grantResults.getOrNull(i) == PackageManager.PERMISSION_GRANTED) "concedido" else "denegado")
        }
        refrescar()
    }

    /** Primeros 8 caracteres de la huella SHA-256 del certificado: debe ser igual en todas las versiones. */
    companion object { private const val ELEGIR_CONTACTO = 7 }

    private fun huellaFirma(): String = try {
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = info.signingInfo!!.apkContentsSigners.first().toByteArray()
        val h = MessageDigest.getInstance("SHA-256").digest(cert).joinToString("") { "%02X".format(it) }.take(8)
        if (BuildConfig.FIRMA_ESTABLE) h else "$h (temporal)"
    } catch (e: Exception) { "?" }
}
