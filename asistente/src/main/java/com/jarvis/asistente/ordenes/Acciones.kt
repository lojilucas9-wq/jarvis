package com.jarvis.asistente.ordenes

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.provider.Settings
import com.jarvis.asistente.contactos.Contactos
import com.jarvis.asistente.memoria.Memoria
import com.jarvis.asistente.util.Registro
import java.util.Calendar
import java.util.Locale

/**
 * Guardián y ejecutor de acciones. Solo existen las acciones de esta lista: lo que no está aquí,
 * JARVIS no lo puede hacer. Reglas (Fase 1):
 *  - Riesgo bajo: se hace.  - Medio: se hace y se dice qué se hizo.  - Alto: pide confirmación (etapa 5).
 *  - Con el teléfono bloqueado, solo riesgo bajo.
 * Devuelve la frase que JARVIS dirá en voz alta. El registro anota el tipo de acción y el resultado,
 * nunca lo que dijo el usuario.
 */
object Acciones {
    private const val PARTE = "Acción"

    fun ejecutar(ctx: Context, o: Orden): String {
        val bloqueado = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (bloqueado && o.riesgo != Riesgo.BAJO) {
            Registro.anotar(ctx, PARTE, "${o.tipo}: rechazada, teléfono bloqueado (riesgo ${o.riesgo})")
            return "Señor, desbloquee el teléfono para eso, por favor."
        }
        if (o.riesgo == Riesgo.ALTO) {
            Registro.anotar(ctx, PARTE, "${o.tipo}: rechazada, riesgo alto todavía no disponible")
            return "Eso todavía no lo tengo permitido, señor."
        }
        return try {
            val r = hacer(ctx, o)
            Registro.anotar(ctx, PARTE, "${o.tipo}: hecha")
            r
        } catch (e: Exception) {
            Registro.anotar(ctx, PARTE, "${o.tipo}: ERROR ${e.javaClass.simpleName}: ${e.message}")
            "Lo siento, señor, no pude hacerlo."
        }
    }

    /** Resultado de preparar una acción de riesgo alto. */
    sealed class Preparacion {
        /**
         * JARVIS pregunta [pregunta]; si el señor dice «sí», dice [antes] y ejecuta [hacer].
         * pregunta == null: sin pregunta (WhatsApp: el señor revisa el mensaje y él mismo toca Enviar).
         */
        class Pregunta(val pregunta: String?, val antes: String, val hacer: () -> Unit) : Preparacion()
        /** No se puede (falta permiso, no encontró el contacto, teléfono bloqueado…): solo se dice. */
        class Respuesta(val texto: String) : Preparacion()
    }

    /**
     * Riesgo alto (etapa 5): busca el contacto y arma la pregunta de confirmación. Nada se hace
     * hasta que el servicio oye el «sí». El registro anota solo el tipo, nunca el nombre ni el mensaje.
     */
    fun preparar(ctx: Context, o: Orden): Preparacion {
        if (ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            Registro.anotar(ctx, PARTE, "${o.tipo}: rechazada, teléfono bloqueado (riesgo ${o.riesgo})")
            return Preparacion.Respuesta("Señor, desbloquee el teléfono para eso, por favor.")
        }
        if (!Contactos.hayPermiso(ctx)) return Preparacion.Respuesta(
            "Necesito permiso para ver sus contactos, señor. Puede darlo desde mi aplicación.")
        val nombreDicho = when (o) { is Orden.Llamar -> o.nombre; is Orden.WhatsApp -> o.nombre; else -> "" }
        val c = try { Contactos.buscar(ctx, nombreDicho) } catch (e: Exception) {
            Registro.anotar(ctx, PARTE, "${o.tipo}: ERROR al buscar el contacto: ${e.javaClass.simpleName}"); null
        } ?: run {
            Registro.anotar(ctx, PARTE, "${o.tipo}: contacto no encontrado")
            return Preparacion.Respuesta("No encontré a $nombreDicho en sus contactos, señor.")
        }
        return when (o) {
            is Orden.Llamar -> {
                val tel = c.telefono ?: return Preparacion.Respuesta("${c.nombre} no tiene teléfono guardado, señor.")
                if (ctx.checkSelfPermission(android.Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
                    return Preparacion.Respuesta("Necesito permiso para hacer llamadas, señor. Puede darlo desde mi aplicación.")
                Registro.anotar(ctx, PARTE, "llamar: contacto encontrado, esperando confirmación")
                Preparacion.Pregunta("¿Llamo a ${c.nombre}, señor?", "Llamando a ${c.nombre}, señor.") {
                    ctx.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", tel, null), Bundle())
                    Registro.anotar(ctx, PARTE, "llamar: hecha (confirmada)")
                }
            }
            is Orden.WhatsApp -> {
                if (!puedeAbrir(ctx)) return Preparacion.Respuesta(SIN_PERMISO)
                val instalado = try { ctx.packageManager.getPackageInfo("com.whatsapp", 0); true } catch (_: Exception) { false }
                if (!instalado) return Preparacion.Respuesta("No encuentro WhatsApp en el teléfono, señor.")
                val numero = c.whatsapp ?: c.telefono?.let { numeroInternacional(it) }
                    ?: return Preparacion.Respuesta("${c.nombre} no tiene teléfono guardado, señor.")
                Registro.anotar(ctx, PARTE, "whatsapp: contacto encontrado (${if (c.whatsapp != null) "número de WhatsApp" else "número de la agenda"}), preparando")
                // Decisión de mat (15-12): no se lee el mensaje ni se pregunta; queda escrito y él decide si lo envía.
                val pregunta: String? = null
                val antes = if (o.mensaje != null) Frases.whatsappListo() else "Chat de ${c.nombre} abierto, señor."
                Preparacion.Pregunta(pregunta, antes) {
                    val url = "https://wa.me/$numero" + (o.mensaje?.let { "?text=" + Uri.encode(it) } ?: "")
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    Registro.anotar(ctx, PARTE, "whatsapp: mensaje preparado; falta que el señor lo revise y toque Enviar")
                }
            }
            else -> Preparacion.Respuesta(Frases.noSe())
        }
    }

    /** Número de la agenda a formato internacional sin «+», para wa.me. Argentina por defecto. */
    private fun numeroInternacional(tel: String): String? {
        val e164 = PhoneNumberUtils.formatNumberToE164(tel, "AR") ?: return tel.filter { it.isDigit() }.takeIf { it.length >= 8 }
        var d = e164.filter { it.isDigit() }
        // Celulares de Argentina en WhatsApp: 54 9 + área + número (sin el 15).
        if (d.startsWith("54") && !d.startsWith("549")) d = "549" + d.substring(2)
        return d
    }

    private fun hacer(ctx: Context, o: Orden): String = when (o) {
        Orden.Hora -> hora()
        Orden.Fecha -> fecha()
        Orden.Bateria -> {
            val bm = ctx.getSystemService(BatteryManager::class.java)
            val n = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            "La batería está al $n por ciento${if (bm.isCharging) ", y cargando" else ""}, señor."
        }
        is Orden.Linterna -> linterna(ctx, o.encender)
        is Orden.Volumen -> volumen(ctx, o)
        Orden.Despedida -> Frases.despedida()
        Orden.Cancelar -> Frases.cancelar()
        is Orden.QuitarAlarma -> quitarAlarma(ctx, o.hora, o.minuto)
        is Orden.Temporizador -> temporizador(ctx, o.segundos)
        is Orden.Alarma -> alarma(ctx, o.hora, o.minuto)
        is Orden.AbrirApp -> abrir(ctx, o.nombre)
        is Orden.Recordar -> {
            Memoria.recordar(ctx, o.dato)
            Frases.anotado()
        }
        Orden.QueRecuerdas -> {
            val d = Memoria.datos(ctx)
            if (d.isEmpty()) "Todavía no me pidió recordar nada, señor."
            else "Recuerdo ${if (d.size == 1) "esto" else "estas ${d.size} cosas"}, señor: " + d.joinToString(". ") + "."
        }
        is Orden.Olvidar -> if (o.que == null) {
            Memoria.olvidarTodo(ctx); "Hecho, señor. He borrado todo lo que me pidió recordar."
        } else {
            val n = Memoria.olvidar(ctx, o.que, Interprete::normalizar)
            if (n == 0) "No tenía nada anotado sobre eso, señor." else "Olvidado, señor."
        }
        is Orden.Charla -> o.respuesta
        is Orden.Llamar, is Orden.WhatsApp -> "Eso necesita su confirmación, señor."
        Orden.Desconocida -> Frases.noSe()
    }

    // ---------------------------------------------------------------- riesgo bajo

    private fun hora(): String {
        val c = Calendar.getInstance()
        val h24 = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        val h = if (h24 % 12 == 0) 12 else h24 % 12
        val momento = when (h24) { in 0..5 -> "de la madrugada"; in 6..11 -> "de la mañana"; in 12..19 -> "de la tarde"; else -> "de la noche" }
        val minutos = when (m) { 0 -> " en punto"; 15 -> " y cuarto"; 30 -> " y media"; else -> " y $m" }
        return if (h == 1) "Es la una$minutos $momento, señor." else "Son las $h$minutos $momento, señor."
    }

    private fun fecha(): String {
        val c = Calendar.getInstance()
        val es = Locale.forLanguageTag("es")
        val dia = c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, es)
        val mes = c.getDisplayName(Calendar.MONTH, Calendar.LONG, es)
        return "Hoy es $dia ${c.get(Calendar.DAY_OF_MONTH)} de $mes de ${c.get(Calendar.YEAR)}, señor."
    }

    private fun linterna(ctx: Context, encender: Boolean): String {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Este teléfono no tiene linterna disponible, señor."
        cm.setTorchMode(id, encender)
        return if (encender) "Linterna encendida, señor." else "Linterna apagada, señor."
    }

    private fun volumen(ctx: Context, o: Orden.Volumen): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        val s = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(s)
        val nuevo = when {
            o.nivel != null -> (o.nivel * max + 50) / 100
            else -> (am.getStreamVolume(s) + o.delta * maxOf(1, max / 6)).coerceIn(0, max)
        }
        am.setStreamVolume(s, nuevo, 0)
        val pct = nuevo * 100 / max
        return if (pct == 0) "Volumen en silencio, señor." else "Volumen al $pct por ciento, señor."
    }

    // ---------------------------------------------------------------- riesgo medio (abren otra app)

    /** Abrir otra app desde segundo plano exige «Mostrar sobre otras apps» (y en HyperOS, ventanas emergentes). */
    private fun puedeAbrir(ctx: Context) = Settings.canDrawOverlays(ctx)

    private const val SIN_PERMISO = "Para eso necesito el permiso de mostrar sobre otras apps, señor. Ábrame y tóquelo en Permisos."

    private fun temporizador(ctx: Context, segundos: Int): String {
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        ctx.startActivity(Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, segundos)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Temporizador de ${duracionHablada(segundos)}, señor."
    }

    private fun alarma(ctx: Context, h: Int, m: Int): String {
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        ctx.startActivity(Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Alarma para ${horaHablada(h, m)}, señor."
    }

    /**
     * El reloj de Xiaomi no deja que otras apps quiten alarmas (ACTION_DISMISS_ALARM solo lo abre).
     * Por ahora se abre la lista de alarmas y se avisa; en la etapa 6 JARVIS tendrá alarmas propias.
     */
    private fun quitarAlarma(ctx: Context, h: Int?, m: Int?): String {
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        ctx.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Le abrí el reloj, señor. Desactívela allí, por favor; el reloj no me permite quitarla yo."
    }

    private fun abrir(ctx: Context, nombre: String): String {
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        val pm = ctx.packageManager
        val buscado = Interprete.normalizar(nombre).replace(" ", "")
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it to Interprete.normalizar(it.loadLabel(pm).toString()).replace(" ", "") }
        val elegida = apps.firstOrNull { it.second == buscado }
            ?: apps.filter { it.second.startsWith(buscado) || buscado.startsWith(it.second) }.minByOrNull { it.second.length }
            ?: apps.filter { it.second.contains(buscado) }.minByOrNull { it.second.length }
            ?: return "No encontré esa aplicación, señor."
        val info = elegida.first.activityInfo
        if (info.packageName == ctx.packageName) return "Ya estoy abierto, señor."
        val i = pm.getLaunchIntentForPackage(info.packageName) ?: return "No puedo abrir esa aplicación, señor."
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Abriendo ${elegida.first.loadLabel(pm)}, señor."
    }

    /** 7:30 → «las 7 y media de la mañana»; 13:00 → «la una de la tarde». */
    private fun horaHablada(h: Int, m: Int): String {
        val hh = if (h % 12 == 0) 12 else h % 12
        val momento = when (h) { in 0..5 -> "de la madrugada"; in 6..11 -> "de la mañana"; in 12..19 -> "de la tarde"; else -> "de la noche" }
        val mm = when (m) { 0 -> ""; 15 -> " y cuarto"; 30 -> " y media"; else -> " y $m" }
        return "${if (hh == 1) "la una" else "las $hh"}$mm $momento"
    }

    private fun duracionHablada(s: Int): String {
        val h = s / 3600; val m = (s % 3600) / 60; val seg = s % 60
        val partes = mutableListOf<String>()
        if (h > 0) partes += if (h == 1) "una hora" else "$h horas"
        if (m > 0) partes += if (m == 1) "un minuto" else "$m minutos"
        if (seg > 0) partes += if (seg == 1) "un segundo" else "$seg segundos"
        return partes.joinToString(" y ")
    }

}
