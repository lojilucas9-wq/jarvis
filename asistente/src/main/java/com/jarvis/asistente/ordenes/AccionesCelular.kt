package com.jarvis.asistente.ordenes

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import android.telecom.TelecomManager
import com.jarvis.asistente.documentos.Documentos
import com.jarvis.asistente.grabar.Grabadora
import com.jarvis.asistente.grabar.VideoActivity
import com.jarvis.asistente.imagenes.Imagenes
import com.jarvis.asistente.pantalla.Pantalla
import com.jarvis.asistente.rutinas.Rutinas
import com.jarvis.asistente.util.Registro
import java.util.Calendar
import java.util.TimeZone

/** Cumple las [OrdenCelular]. La llama [Acciones], que ya revisó el riesgo y el bloqueo. "" = hecho, sin decir nada. */
object AccionesCelular {
    private const val PARTE = "Celular"
    private const val SIN_VENTANAS = "Para eso necesito el permiso de mostrar sobre otras apps, señor. Ábrame y tóquelo en Permisos."

    fun hacer(ctx: Context, o: OrdenCelular): String = when (o) {
        is OrdenCelular.Dictar, is OrdenCelular.SeguirDocumento, is OrdenCelular.CrearRutina -> "Eso lo hago conversando, señor. Dígamelo por voz."
        is OrdenCelular.AbrirDocumento -> abrirDocumento(ctx, o.nombre)
        OrdenCelular.ListarDocumentos -> listarDocumentos(ctx)
        is OrdenCelular.RedPerfil -> perfil(ctx, o)
        is OrdenCelular.RedBuscar -> if (o.red.buscar == null) "En ${o.red.nombre} no puedo buscar, señor." else abrirRed(ctx, o.red, o.red.buscar, o.que)
        is OrdenCelular.PublicarImagen -> publicarImagen(ctx, o)
        is OrdenCelular.PublicarTexto -> if (o.red.publicar == null) "${o.red.nombre} no me deja dejar un texto escrito, señor. Sí puedo dejarle una foto lista."
            else abrirRed(ctx, o.red, o.red.publicar, o.texto).ifEmpty { "Lo dejé escrito, señor. Revíselo y publique." }
        is OrdenCelular.Navegar -> mapa(ctx, "google.navigation:q=" + Uri.encode(o.destino))
        is OrdenCelular.MapaBuscar -> mapa(ctx, "geo:0,0?q=" + Uri.encode(o.que))
        is OrdenCelular.CrearCita -> crearCita(ctx, o)
        is OrdenCelular.LeerAgenda -> leerAgenda(ctx, o.dia)
        OrdenCelular.Atender -> llamada(ctx, true)
        OrdenCelular.Cortar -> llamada(ctx, false)
        is OrdenCelular.Video -> video(ctx, o)
        is OrdenCelular.GrabarAudio -> audio(ctx, o.empezar)
        is OrdenCelular.Brillo -> brillo(ctx, o)
        is OrdenCelular.Giro -> conAjustes(ctx) { Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (o.si) 1 else 0); "" }
        is OrdenCelular.TiempoPantalla -> conAjustes(ctx) {
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, o.segundos.coerceIn(15, 1800) * 1000)
            if (o.segundos > 1800) "Lo máximo es media hora, señor. Así quedó." else "Hecho, señor."
        }
        is OrdenCelular.Interruptor -> panel(ctx, o.panel)
        is OrdenCelular.Timbre -> timbre(ctx, o.modo)
        is OrdenCelular.Pantalla -> Pantalla.atender(ctx, o)
        is OrdenCelular.HacerRutina -> "No tengo una rutina que se llame ${o.nombre}, señor."
        OrdenCelular.ListarRutinas -> Rutinas.lista(ctx).let { l ->
            if (l.isEmpty()) "Todavía no tiene rutinas, señor. Diga, por ejemplo: creá la rutina estudio."
            else "Tiene ${if (l.size == 1) "una rutina" else "${l.size} rutinas"}: " + l.joinToString("; ") { "${it.nombre}, ${it.cuandoTexto().lowercase()}" } + "."
        }
        is OrdenCelular.BorrarRutina -> if (Rutinas.quitar(ctx, o.nombre)) "Rutina borrada, señor." else "No tengo una rutina que se llame ${o.nombre}, señor."
    }

    private fun tiene(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Abre [i]; false si no hay app que lo atienda. */
    private fun abrir(ctx: Context, i: Intent) = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: ActivityNotFoundException) { false }

    // ── Documentos ──

    private fun abrirDocumento(ctx: Context, nombre: String?): String {
        if (!Settings.canDrawOverlays(ctx)) return SIN_VENTANAS
        val d = Documentos.buscar(ctx, nombre) ?: return if (nombre == null) "Todavía no escribimos ningún documento, señor." else "No encuentro ese documento, señor."
        return if (Documentos.abrir(ctx, d)) "" else "No tiene Word ni otra app para abrirlo, señor."
    }

    private fun listarDocumentos(ctx: Context): String {
        val l = Documentos.lista(ctx)
        if (l.isEmpty()) return "Todavía no escribimos ningún documento, señor."
        return (if (l.size == 1) "Hay uno: " else "Hay ${l.size}. Los últimos: ") + l.take(4).joinToString("; ") { it.nombre } + "."
    }

    // ── Redes ──

    private fun abrirRed(ctx: Context, red: Red, plantilla: String, dato: String): String {
        if (!Settings.canDrawOverlays(ctx)) return SIN_VENTANAS
        val uri = Uri.parse(plantilla.replace("{q}", Uri.encode(dato)))
        // Primero la app; si no está instalada o no acepta esa dirección, el navegador.
        if (abrir(ctx, Intent(Intent.ACTION_VIEW, uri).setPackage(red.paquete))) return ""
        Registro.anotar(ctx, PARTE, "${red.nombre}: la app no aceptó el enlace; se abre en el navegador")
        return if (abrir(ctx, Intent(Intent.ACTION_VIEW, uri))) "" else "No pude abrir ${red.nombre}, señor."
    }

    /** Un nombre de una palabra se toma como usuario; con más palabras no se puede saber cuál es: se busca. */
    private fun perfil(ctx: Context, o: OrdenCelular.RedPerfil): String {
        val quien = o.quien.trim().removePrefix("arroba ").removePrefix("@")
        val usuario = quien.replace(" punto ", ".").replace(" guion bajo ", "_").replace(" guion ", "-")
        if (' ' !in usuario && o.red.perfil != null) return abrirRed(ctx, o.red, o.red.perfil, usuario)
        return abrirRed(ctx, o.red, o.red.buscar ?: return "Dígame el usuario exacto, señor.", quien)
    }

    private fun publicarImagen(ctx: Context, o: OrdenCelular.PublicarImagen): String {
        if (!Settings.canDrawOverlays(ctx)) return SIN_VENTANAS
        if (!tiene(ctx, Manifest.permission.READ_MEDIA_IMAGES)) return "Necesito permiso para ver sus fotos, señor. Puede darlo desde mi aplicación."
        val img = Imagenes.ultima(ctx, o.captura) ?: return if (o.captura) "No encuentro ninguna captura de pantalla, señor." else "No encuentro ninguna foto, señor."
        val i = Intent(Intent.ACTION_SEND).setType(img.tipo).setPackage(o.red.paquete).putExtra(Intent.EXTRA_STREAM, img.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri("", img.uri)
        return if (abrir(ctx, i)) "Está lista en ${o.red.nombre}, señor. Usted la publica." else "No encuentro ${o.red.nombre} en el teléfono, señor."
    }

    // ── Mapas ──

    private fun mapa(ctx: Context, uri: String): String {
        if (!Settings.canDrawOverlays(ctx)) return SIN_VENTANAS
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        return if (abrir(ctx, Intent(i).setPackage("com.google.android.apps.maps")) || abrir(ctx, i)) "" else "No encuentro Google Maps en el teléfono, señor."
    }

    // ── Agenda ──

    @SuppressLint("MissingPermission")
    private fun crearCita(ctx: Context, o: OrdenCelular.CrearCita): String {
        if (!tiene(ctx, Manifest.permission.WRITE_CALENDAR) || !tiene(ctx, Manifest.permission.READ_CALENDAR)) return SIN_AGENDA
        // El calendario principal de su cuenta; si no, el primero donde se pueda escribir.
        val cal = ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${CalendarContract.Calendars.VISIBLE} = 1", null,
            "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars._ID} ASC")?.use { if (it.moveToFirst()) it.getLong(0) else null }
            ?: return "No encuentro ningún calendario en el teléfono, señor. Abra Google Calendar una vez con su cuenta."
        val v = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, cal)
            put(CalendarContract.Events.TITLE, o.titulo)
            put(CalendarContract.Events.DTSTART, o.cuando)
            put(CalendarContract.Events.DTEND, o.cuando + 3_600_000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.HAS_ALARM, 1)
        }
        val id = ContentUris.parseId(ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: return "No pude guardar la cita, señor.")
        ctx.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, id); put(CalendarContract.Reminders.MINUTES, 30)
            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
        })
        val c = Calendar.getInstance().apply { timeInMillis = o.cuando }
        // A más de una semana, el día de la semana solo no alcanza: se dice la fecha.
        val lejos = o.cuando - System.currentTimeMillis() > 6 * 86_400_000L
        val fecha = if (lejos) "para el ${c.get(Calendar.DAY_OF_MONTH)} de ${c.getDisplayName(Calendar.MONTH, Calendar.LONG, java.util.Locale.forLanguageTag("es"))} a ${Acciones.horaHablada(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))}"
            else Acciones.cuandoHablado(o.cuando)
        return "Agendado, señor: ${o.titulo}, $fecha."
    }

    @SuppressLint("MissingPermission")
    private fun leerAgenda(ctx: Context, dia: Int): String {
        if (!tiene(ctx, Manifest.permission.READ_CALENDAR)) return SIN_AGENDA
        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dia); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val desde = c.timeInMillis
        c.add(Calendar.DAY_OF_YEAR, 1)
        val hasta = c.timeInMillis
        val ahora = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, desde); ContentUris.appendId(it, hasta - 1) }.build()
        val eventos = ArrayList<String>()
        ctx.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY),
            "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { q ->
            while (q.moveToNext()) {
                val titulo = q.getString(0)?.trim().orEmpty().ifEmpty { "algo sin título" }
                if (q.getInt(3) == 1) {
                    // Los de todo el día vienen en hora universal: el de ayer o el de mañana puede asomarse.
                    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = q.getLong(1) }
                    val fin = q.getLong(2)
                    val l = Calendar.getInstance().apply { timeInMillis = desde }
                    val hoyUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(l.get(Calendar.YEAR), l.get(Calendar.MONTH), l.get(Calendar.DAY_OF_MONTH)) }.timeInMillis
                    if (u.timeInMillis <= hoyUtc && hoyUtc < fin) eventos += "$titulo, todo el día"
                } else if (q.getLong(2) > ahora) {
                    val h = Calendar.getInstance().apply { timeInMillis = q.getLong(1) }
                    eventos += "$titulo a ${Acciones.horaHablada(h.get(Calendar.HOUR_OF_DAY), h.get(Calendar.MINUTE))}"
                }
            }
        }
        val cuando = when (dia) { 0 -> "hoy"; 1 -> "mañana"; 2 -> "pasado mañana"; else -> Calendar.getInstance().apply { timeInMillis = desde }
            .let { "el ${it.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, java.util.Locale.forLanguageTag("es"))} ${it.get(Calendar.DAY_OF_MONTH)}" } }
        return when {
            eventos.isEmpty() -> "No tiene nada agendado para $cuando, señor."
            else -> "Para $cuando tiene ${if (eventos.size == 1) "una cosa" else "${eventos.size} cosas"}, señor: " + eventos.take(6).joinToString("; ") + "."
        }
    }

    private const val SIN_AGENDA = "Necesito permiso para su calendario, señor. Puede darlo desde mi aplicación, en Permisos."

    // ── Llamadas ──

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun llamada(ctx: Context, atender: Boolean): String {
        if (!tiene(ctx, Manifest.permission.ANSWER_PHONE_CALLS)) return "Necesito permiso para atender llamadas, señor. Puede darlo desde mi aplicación, en Permisos."
        val tm = ctx.getSystemService(TelecomManager::class.java)
        val modo = ctx.getSystemService(AudioManager::class.java).mode
        if (atender) {
            if (modo != AudioManager.MODE_RINGTONE) return "No está entrando ninguna llamada, señor."
            tm.acceptRingingCall(); return ""
        }
        if (modo != AudioManager.MODE_RINGTONE && modo != AudioManager.MODE_IN_CALL) return "No hay ninguna llamada, señor."
        return if (tm.endCall()) "" else "No pude cortarla, señor."
    }

    // ── Video y audio ──

    private fun video(ctx: Context, o: OrdenCelular.Video): String {
        if (!tiene(ctx, Manifest.permission.CAMERA)) return "Necesito permiso para usar la cámara, señor. Puede darlo desde mi aplicación."
        if (!Settings.canDrawOverlays(ctx)) return SIN_VENTANAS
        if (Grabadora.activa) return "Estoy grabando un audio, señor. Primero diga: pará la grabación."
        ctx.startActivity(Intent(ctx, VideoActivity::class.java).putExtra(VideoActivity.EXTRA_SEGUNDOS, o.segundos ?: 0)
            .putExtra(VideoActivity.EXTRA_SELFIE, o.selfie).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ""
    }

    private fun audio(ctx: Context, empezar: Boolean): String {
        if (!empezar) {
            if (!Grabadora.activa) return "No estaba grabando nada, señor."
            val s = Grabadora.terminar(ctx) ?: return "No pude guardar la grabación, señor."
            return "Grabación guardada, señor: ${if (s >= 60) "${s / 60} minutos y ${s % 60} segundos" else "$s segundos"}."
        }
        if (Grabadora.activa) return "Ya estoy grabando, señor."
        return if (Grabadora.empezar(ctx)) "" else "No pude empezar a grabar, señor."
    }

    // ── Ajustes ──

    private fun conAjustes(ctx: Context, f: () -> String) =
        if (Settings.System.canWrite(ctx)) f() else "Necesito el permiso de modificar ajustes, señor. Ábrame y tóquelo en Permisos."

    private fun brillo(ctx: Context, o: OrdenCelular.Brillo) = conAjustes(ctx) {
        val cr = ctx.contentResolver
        if (o.auto != null) {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, if (o.auto) 1 else 0)
        } else {
            val actual = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
            val nuevo = o.nivel?.let { it * 255 / 100 } ?: (actual + o.delta * 51)
            // Con el brillo automático encendido, el teléfono pisaría el valor.
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, nuevo.coerceIn(4, 255))
        }
        ""
    }

    private fun panel(ctx: Context, p: Panel): String {
        if (!Settings.canDrawOverlays(ctx)) return SIN_VENTANAS
        val acciones = when (p) {
            Panel.WIFI -> listOf(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS)
            Panel.BLUETOOTH -> listOf(Settings.ACTION_BLUETOOTH_SETTINGS)
            Panel.DATOS -> listOf(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_WIRELESS_SETTINGS)
            Panel.AVION -> listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            Panel.NFC -> listOf(Settings.Panel.ACTION_NFC, Settings.ACTION_NFC_SETTINGS)
            Panel.UBICACION -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            Panel.COMPARTIR -> listOf("android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS)
            Panel.AHORRO -> listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        }
        for (a in acciones) if (try { abrir(ctx, Intent(a)) } catch (_: SecurityException) { false }) return "Aquí tiene ${p.nombre}, señor. Android me pide que lo toque usted."
        return "No encontré ese ajuste, señor."
    }

    private fun timbre(ctx: Context, modo: String): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (modo == "silencio" && !ctx.getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted)
            return "Para silenciarlo necesito el permiso de no molestar, señor. Ábrame y tóquelo en Permisos."
        try {
            am.ringerMode = when (modo) { "vibrar" -> AudioManager.RINGER_MODE_VIBRATE; "silencio" -> AudioManager.RINGER_MODE_SILENT; else -> AudioManager.RINGER_MODE_NORMAL }
        } catch (_: SecurityException) { return "Con el no molestar activado no me deja, señor. Déme el permiso de no molestar en mi aplicación." }
        return if (modo == "sonido") "Con sonido, señor." else ""
    }
}
