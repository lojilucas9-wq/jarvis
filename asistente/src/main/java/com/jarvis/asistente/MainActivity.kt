package com.jarvis.asistente

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.jarvis.asistente.contactos.Contactos
import com.jarvis.asistente.despertador.Despertador
import com.jarvis.asistente.modelos.Modelos
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.ui.Icono
import com.jarvis.asistente.ui.PaginaAjustes
import com.jarvis.asistente.ui.PaginaAlarmas
import com.jarvis.asistente.ui.PaginaInicio
import com.jarvis.asistente.ui.PaginaMemoria
import com.jarvis.asistente.ui.Piezas
import com.jarvis.asistente.ui.Tema
import com.jarvis.asistente.util.Registro
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Pantalla principal de JARVIS: cuatro pestañas abajo (Inicio, Alarmas, Memoria, Ajustes),
 * con el estilo azul marino y dorado de [Tema].
 */
class MainActivity : Activity() {
    val ui = Handler(Looper.getMainLooper())
    lateinit var pz: Piezas
    private lateinit var contenido: FrameLayout
    private val botonesNav = ArrayList<Pair<ImageView, TextView>>()
    private var pestana = 0
    private var inicio: PaginaInicio? = null
    var aperturas = 0; private set
    /** Descargas en curso: texto de progreso por modelo. */
    val progreso = ConcurrentHashMap<Modelos.Modelo, String>()
    private val descargando = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pz = Piezas(this)
        val prefs = getSharedPreferences("jarvis", MODE_PRIVATE)
        aperturas = prefs.getInt("aperturas", 0) + 1
        prefs.edit().putInt("aperturas", aperturas).apply()
        if (prefs.getString("primera_version", null) == null) prefs.edit().putString("primera_version", BuildConfig.VERSION_NAME).apply()

        window.decorView.setBackgroundColor(Tema.FONDO)
        window.insetsController?.setSystemBarsAppearance(0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)

        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Tema.Cuadricula(this@MainActivity) }
        contenido = FrameLayout(this)
        raiz.addView(contenido, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val nav = navegacion()
        raiz.addView(nav)
        // La app dibuja detrás de las barras del sistema: se deja el espacio justo arriba y abajo.
        raiz.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, 0)
            nav.setPadding(0, pz.dp(6), 0, b.bottom + pz.dp(6))
            ins
        }
        setContentView(raiz)
        pestana = savedInstanceState?.getInt("pestana") ?: 0
        mostrar(pestana)
        Registro.anotar(this, "App", "Abierta (versión ${BuildConfig.VERSION_NAME}, apertura $aperturas)")
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("pestana", pestana) }

    override fun onResume() {
        super.onResume()
        JarvisService.alCambiar = { ui.post { if (pestana == 0) inicio?.actualizar() } }
        refrescar()
    }

    override fun onPause() { JarvisService.alCambiar = null; super.onPause() }

    private fun navegacion(): LinearLayout {
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(0xF0071226.toInt()) }
        val items = listOf(Icono.Tipo.NUCLEO to "Inicio", Icono.Tipo.ALARMA to "Alarmas", Icono.Tipo.MEMORIA to "Memoria", Icono.Tipo.AJUSTES to "Ajustes")
        items.forEachIndexed { i, (icono, nombre) ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                isClickable = true; isFocusable = true; contentDescription = nombre
                setPadding(0, pz.dp(6), 0, pz.dp(4))
                setOnClickListener { mostrar(i) }
            }
            val img = ImageView(this).apply { setImageDrawable(Icono(icono, Tema.TEXTO_2)) }
            val txt = TextView(this).apply { text = nombre; textSize = 11f; typeface = Tema.cuerpo(this@MainActivity); gravity = Gravity.CENTER }
            col.addView(img, LinearLayout.LayoutParams(pz.dp(24), pz.dp(24)))
            col.addView(txt)
            botonesNav += img to txt
            nav.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        // Línea fina arriba de la barra.
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(View(this@MainActivity).apply { setBackgroundColor(0x2EA7B4CC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            addView(nav)
            setBackgroundColor(0xF0071226.toInt())
        }
    }

    /** Cambia de pestaña. */
    fun mostrar(i: Int) {
        pestana = i
        botonesNav.forEachIndexed { k, (img, txt) ->
            val c = if (k == i) Tema.ORO else Tema.TEXTO_2
            (img.drawable as Icono).color(c); txt.setTextColor(c)
        }
        refrescar()
    }

    /** Vuelve a armar la pestaña visible con los datos actuales. */
    fun refrescar() {
        val scrollY = (contenido.getChildAt(0) as? ScrollView)?.scrollY ?: 0
        val mismaPestana = contenido.tag == pestana
        if (pestana == 0 && mismaPestana && inicio != null) { inicio?.actualizar(); return }
        contenido.removeAllViews()
        val vista = when (pestana) {
            0 -> PaginaInicio(this).also { inicio = it }.vista()
            1 -> PaginaAlarmas(this).vista()
            2 -> PaginaMemoria(this).vista()
            else -> PaginaAjustes(this).vista()
        }
        if (pestana != 0) inicio = null
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(vista) }
        contenido.addView(scroll)
        contenido.tag = pestana
        if (mismaPestana) scroll.post { scroll.scrollTo(0, scrollY) }
        if (pestana == 0) inicio?.actualizar()
    }

    fun dialogo() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
    fun aviso(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    // ── Escucha ──────────────────────────────────────────────────────────

    fun tocarNucleo() {
        when {
            !JarvisService.activo -> encenderEscucha()
            JarvisService.microfonoPausado -> startService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACCION_REANUDAR))
            else -> startService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACCION_PAUSAR))
        }
        ui.postDelayed({ refrescar() }, 400)
    }

    fun encenderEscucha() {
        if (!tienePermiso(Manifest.permission.RECORD_AUDIO)) { pedirPermisos(); return }
        JarvisService.encender(this)
        ui.postDelayed({ refrescar() }, 400)
    }

    fun apagarEscucha() {
        if (!JarvisService.activo) return
        JarvisService.apagar(this, "desde la app")
        aviso("JARVIS apagado. Toque el núcleo para encenderlo.")
        ui.postDelayed({ refrescar() }, 400)
    }

    fun marcar(bien: Boolean) {
        val prefs = getSharedPreferences("jarvis", MODE_PRIVATE)
        val k = if (bien) "bienUso" else "malUso"
        val n = prefs.getInt(k, 0) + 1
        prefs.edit().putInt(k, n).apply()
        Registro.anotar(this, "Uso", "Orden «${JarvisService.ultimaAccion ?: "?"}» marcada como ${if (bien) "funcionó" else "NO funcionó"} (total $k: $n)")
        aviso(if (bien) "Anotado: funcionó." else "Anotado: no funcionó. Gracias, lo reviso en el resumen.")
    }

    // ── Permisos ─────────────────────────────────────────────────────────

    class Permiso(val nombre: String, val motivo: String, val ok: Boolean, val manual: Boolean = false, val pedir: () -> Unit)

    fun permisos(): List<Permiso> {
        val nm = getSystemService(NotificationManager::class.java)
        val ajustesApp = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        return listOf(
            Permiso("Micrófono y notificaciones", "Para escuchar «Jarvis»",
                tienePermiso(Manifest.permission.RECORD_AUDIO) && tienePermiso(Manifest.permission.POST_NOTIFICATIONS)) { pedirPermisos() },
            Permiso("Contactos y llamadas", "Para llamar y preparar WhatsApp",
                tienePermiso(Manifest.permission.READ_CONTACTS) && tienePermiso(Manifest.permission.CALL_PHONE)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 2) },
            Permiso("Cámara y fotos", "Para sacar fotos por voz y mandar la última captura",
                tienePermiso(Manifest.permission.CAMERA) && tienePermiso(Manifest.permission.READ_MEDIA_IMAGES)) {
                requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.READ_MEDIA_IMAGES), 3) },
            Permiso("Agenda", "Para anotar citas y decirle qué tiene hoy",
                tienePermiso(Manifest.permission.READ_CALENDAR) && tienePermiso(Manifest.permission.WRITE_CALENDAR)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 4) },
            Permiso("Atender y cortar llamadas", "«Jarvis, atendé» mientras suena", tienePermiso(Manifest.permission.ANSWER_PHONE_CALLS)) {
                requestPermissions(arrayOf(Manifest.permission.ANSWER_PHONE_CALLS), 5) },
            Permiso("Modificar ajustes", "Para el brillo y el giro de la pantalla", Settings.System.canWrite(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) },
            Permiso("Asistente del teléfono", "Reemplaza a Gemini en el botón · lee la pantalla cuando se lo pide",
                getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)) { elegirAsistente() },
            Permiso("Alarmas exactas", "Sin esto, la alarma puede sonar tarde",
                getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) },
            Permiso("Alarma a pantalla completa", "Para que aparezca encima del bloqueo", nm.canUseFullScreenIntent()) {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))) },
            Permiso("Mostrar sobre otras apps", "Para abrir apps, alarmas y temporizadores", Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) },
            Permiso("No molestar", "Para el modo noche («buenas noches, Jarvis»)", nm.isNotificationPolicyAccessGranted) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
            // HyperOS no deja que una app sepa si los tiene: se revisan a mano.
            Permiso("Ventanas emergentes de HyperOS", "Permiso propio de Xiaomi", true, manual = true) { abrirPermisosHyperOs() },
            Permiso("Inicio automático y batería", "«Inicio automático» y batería «Sin restricciones»", true, manual = true) { ajustesApp() },
        )
    }

    /** Android no deja pedirlo con un cartel: se abre la pantalla donde se elige. */
    fun elegirAsistente() {
        for (accion in listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS))
            try { startActivity(Intent(accion)); aviso("Elija JARVIS como app de asistente digital."); return } catch (_: Exception) {}
    }

    fun permisosFaltantes() = permisos().count { !it.ok }

    fun tienePermiso(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun pedirPermisos() = requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permissions.forEachIndexed { i, s ->
            Registro.anotar(this, "Permisos", "${s.substringAfterLast('.')}: " +
                if (grantResults.getOrNull(i) == PackageManager.PERMISSION_GRANTED) "concedido" else "denegado")
        }
        refrescar()
    }

    /** HyperOS tiene su propio permiso «Ventanas emergentes en segundo plano»; si no existe esa pantalla, se abren los datos de la app. */
    fun abrirPermisosHyperOs() {
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", packageName)
        try { startActivity(miui) } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        Registro.anotar(this, "Permisos", "Abierta la pantalla de permisos de HyperOS")
    }

    // ── Modelos ──────────────────────────────────────────────────────────

    fun descargar(m: Modelos.Modelo) {
        if (!Modelos.conWifi(this)) { aviso("Conéctese a una red Wi-Fi para descargarlo."); return }
        if (!descargando.compareAndSet(false, true)) { aviso("Espere a que termine la otra descarga."); return }
        Registro.anotar(this, "Modelos", "Descarga iniciada: ${m.name}")
        progreso[m] = "Empezando…"; refrescar()
        thread(name = "jarvis-descarga") {
            try {
                Modelos.descargar(this, m, progreso = { s -> progreso[m] = s; ui.post { refrescar() } },
                    alReintentar = { n, motivo -> Registro.anotar(this, "Modelos", "Corte en ${m.name} (intento $n): $motivo; se retoma") })
                Registro.anotar(this, "Modelos", "Descarga completa: ${m.name} (${Modelos.ocupaMb(this, m)} MB)")
                progreso.remove(m)
            } catch (e: Exception) {
                Registro.anotar(this, "Modelos", "ERROR en la descarga de ${m.name}: ${e.message}")
                progreso[m] = "Error: ${e.message}. Toque para reintentar."
            } finally {
                descargando.set(false)
                ui.post { refrescar() }
            }
        }
    }

    // ── Apodos, sonido y otras pantallas del sistema ──────────────────────

    fun elegirContacto() = try { startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI), ELEGIR_CONTACTO) }
        catch (_: Exception) { aviso("No se pudo abrir la agenda") }

    fun importarVoz() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("application/zip"), IMPORTAR_VOZ)

    fun elegirSonido() {
        dialogo().setTitle("Sonido del despertador").setItems(arrayOf("Un tono de alarma", "Una canción del teléfono", "El tono del teléfono")) { _, i ->
            when (i) {
                0 -> startActivityForResult(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Despertador.sonido(this)), ELEGIR_TONO)
                1 -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), ELEGIR_CANCION)
                else -> { Despertador.elegirSonido(this, null, null); Registro.anotar(this, "Ajustes", "Sonido del despertador cambiado"); refrescar() }
            }
        }.show()
    }

    @Deprecated("Activity simple: se usa la API clásica")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            ELEGIR_CONTACTO -> apodoPara(data.data ?: return)
            ELEGIR_TONO -> {
                val uri: Uri? = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                val nombre = uri?.let { try { RingtoneManager.getRingtone(this, it)?.getTitle(this) } catch (_: Exception) { null } } ?: "Tono elegido"
                Despertador.elegirSonido(this, uri, nombre)
                Registro.anotar(this, "Ajustes", "Sonido del despertador cambiado")
            }
            IMPORTAR_VOZ -> {
                val uri = data.data ?: return
                aviso("Importando su voz… puede tardar un minuto.")
                kotlin.concurrent.thread {
                    val msg = try {
                        com.jarvis.asistente.voz.VozPropia.importar(this, uri) { p -> ui.post { aviso(p) } }
                    } catch (e: Exception) { "No se pudo importar: ${e.message}" }
                    ui.post { aviso(msg); refrescar() }
                }
            }
            ELEGIR_CANCION -> {
                val uri = data.data ?: return
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                var nombre = "Canción elegida"
                try { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) nombre = c.getString(0) } } catch (_: Exception) {}
                Despertador.elegirSonido(this, uri, nombre)
                Registro.anotar(this, "Ajustes", "Sonido del despertador cambiado")
            }
        }
        refrescar()
    }

    private fun apodoPara(uri: Uri) {
        var id = -1L; var nombre = ""
        try {
            contentResolver.query(uri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { c ->
                if (c.moveToFirst()) { id = c.getLong(0); nombre = c.getString(1) ?: "" }
            }
        } catch (_: Exception) {}
        if (id < 0) { aviso("No se pudo leer el contacto"); return }
        val campo = EditText(this).apply { hint = "Apodo, por ejemplo: mamá" }
        dialogo().setTitle("Apodo para $nombre").setView(marcoCampo(campo))
            .setPositiveButton("Guardar") { _, _ ->
                val apodo = campo.text.toString().trim()
                if (apodo.isNotEmpty()) {
                    Contactos.guardarApodo(this, apodo, id, nombre)
                    Registro.anotar(this, "Apodos", "Apodo agregado (total: ${Contactos.apodos(this).size})")
                    refrescar()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    /** Un campo de texto con márgenes, para los diálogos. */
    fun marcoCampo(campo: EditText) = FrameLayout(this).apply {
        setPadding(pz.dp(22), pz.dp(8), pz.dp(22), 0); addView(campo)
    }

    fun compartir(titulo: String, texto: String) = startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${encabezado()}$texto"), titulo))

    fun encabezado() = "JARVIS ${BuildConfig.VERSION_NAME} · firma ${huellaFirma()}\n"

    /** Primeros 8 caracteres de la huella SHA-256 del certificado: debe ser igual en todas las versiones. */
    fun huellaFirma(): String = try {
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = info.signingInfo!!.apkContentsSigners.first().toByteArray()
        val h = MessageDigest.getInstance("SHA-256").digest(cert).joinToString("") { "%02X".format(it) }.take(8)
        if (BuildConfig.FIRMA_ESTABLE) h else "$h (temporal)"
    } catch (e: Exception) { "?" }

    companion object {
        private const val ELEGIR_CONTACTO = 7
        private const val ELEGIR_TONO = 8
        private const val ELEGIR_CANCION = 9
        const val IMPORTAR_VOZ = 47
    }
}
