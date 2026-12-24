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
import com.jarvis.asistente.clima.Clima
import com.jarvis.asistente.contactos.Contactos
import com.jarvis.asistente.despertador.Despertador
import com.jarvis.asistente.despertador.Recordatorios
import com.jarvis.asistente.lista.Lista
import com.jarvis.asistente.memoria.Memoria
import com.jarvis.asistente.musica.Musica
import com.jarvis.asistente.tele.Tele
import com.jarvis.asistente.util.Registro
import java.util.Calendar
import java.util.Locale

/**
 * Guardián y ejecutor de acciones. Solo existen las acciones de esta lista: lo que no está aquí,
 * JARVIS no lo puede hacer. Reglas (Fase 1):
 *  - Riesgo bajo: se hace.  - Medio: se hace y se dice qué se hizo.  - Alto: pide confirmación (etapa 5).
 *  - Con el teléfono bloqueado, solo riesgo bajo.
 * Devuelve la frase que JARVIS dirá en voz alta; "" = la orden se cumplió y no hace falta decir nada
 * (pedido de mat: volumen, abrir apps, música, tele… se hacen sin repetir la acción). El registro anota el tipo de acción y el resultado,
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
        val nombreDicho = when (o) { is Orden.Llamar -> o.nombre; is Orden.WhatsApp -> o.nombre; is Orden.EnviarImagen -> o.nombre; else -> "" }
        if (o is Orden.EnviarImagen && ctx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED)
            return Preparacion.Respuesta("Necesito permiso para ver sus fotos, señor. Puede darlo desde mi aplicación.")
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
                    ctx.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", tel, null),
                        Bundle().apply { if (o.altavoz) putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true) })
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
            is Orden.EnviarImagen -> {
                if (!puedeAbrir(ctx)) return Preparacion.Respuesta(SIN_PERMISO)
                val instalado = try { ctx.packageManager.getPackageInfo("com.whatsapp", 0); true } catch (_: Exception) { false }
                if (!instalado) return Preparacion.Respuesta("No encuentro WhatsApp en el teléfono, señor.")
                val img = com.jarvis.asistente.imagenes.Imagenes.ultima(ctx, o.captura) ?: run {
                    Registro.anotar(ctx, PARTE, "enviar imagen: no hay ${if (o.captura) "capturas" else "fotos"}")
                    return Preparacion.Respuesta(if (o.captura) "No encuentro ninguna captura de pantalla, señor." else "No encuentro ninguna foto, señor.")
                }
                val numero = c.whatsapp ?: c.telefono?.let { numeroInternacional(it) }
                    ?: return Preparacion.Respuesta("${c.nombre} no tiene teléfono guardado, señor.")
                val vieja = System.currentTimeMillis() - img.fecha > 24 * 3600_000L
                Registro.anotar(ctx, PARTE, "enviar imagen: contacto e imagen encontrados${if (vieja) " (de hace más de un día)" else ""}, preparando")
                val antes = if (vieja) "Todo listo, señor. Ojo: esa ${if (o.captura) "captura" else "foto"} es de ${Memoria.cuando(img.fecha)}." else Frases.whatsappListo()
                Preparacion.Pregunta(null, antes) {
                    val i = Intent(Intent.ACTION_SEND).setType(img.tipo).setPackage("com.whatsapp")
                        .putExtra(Intent.EXTRA_STREAM, img.uri)
                        .putExtra("jid", "$numero@s.whatsapp.net")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    i.clipData = android.content.ClipData.newRawUri("", img.uri)
                    ctx.startActivity(i)
                    Registro.anotar(ctx, PARTE, "enviar imagen: lista en WhatsApp; falta que el señor toque Enviar")
                }
            }
            else -> Preparacion.Respuesta(Frases.noSe())
        }
    }

    private fun mandarAPc(ctx: Context, o: Orden.MandarAPc): String {
        val P = com.jarvis.asistente.puente.Puente
        if (!P.encendido && !P.encender(ctx)) return "No pude abrir la conexión con la computadora, señor."
        if (P.emparejados(ctx) == 0) return "Primero empareje la computadora, señor: abra mi aplicación, pestaña Ajustes, Computadora."
        when (o.que) {
            "texto" -> P.enviarTexto(o.texto ?: return Frases.noSe())
            else -> {
                if (ctx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED)
                    return "Necesito permiso para ver sus fotos, señor. Puede darlo desde mi aplicación."
                val img = com.jarvis.asistente.imagenes.Imagenes.ultima(ctx, o.que == "captura")
                    ?: return if (o.que == "captura") "No encuentro ninguna captura de pantalla, señor." else "No encuentro ninguna foto, señor."
                if (!P.enviarArchivo(ctx, img.uri, null)) return "No pude leer la imagen, señor."
            }
        }
        return if (P.pcConectada()) "" else "Listo, señor. Le llegará cuando abra la página en la computadora."
    }

    /** Abre la cámara de JARVIS: cuenta 3-2-1, saca la foto y la guarda en el álbum JARVIS. */
    private fun foto(ctx: Context, selfie: Boolean): String {
        if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return "Necesito permiso para usar la cámara, señor. Puede darlo desde mi aplicación."
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        ctx.startActivity(Intent(ctx, com.jarvis.asistente.imagenes.FotoActivity::class.java)
            .putExtra(com.jarvis.asistente.imagenes.FotoActivity.EXTRA_SELFIE, selfie)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ""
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
            bateria(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), bm.isCharging)
        }
        is Orden.Linterna -> linterna(ctx, o.encender)
        is Orden.Volumen -> volumen(ctx, o)
        Orden.Despedida -> Frases.despedida()
        Orden.Apagar -> Frases.apagar()
        Orden.Cancelar -> Frases.cancelar()
        is Orden.QuitarAlarma -> quitarAlarma(ctx, o.hora, o.minuto, o.todas)
        Orden.ListarAlarmas -> listarAlarmas(ctx)
        is Orden.Clima -> (if (o.dia == 0 && o.dias == 1) Clima.hoy(ctx) else Clima.pronostico(ctx, o.dia, o.dias)) ?: if (Clima.lugar(ctx) == null) "Primero indíqueme su ciudad en los ajustes, señor." else "No pude consultar el clima, señor."
        is Orden.Recordatorio -> recordatorio(ctx, o)
        Orden.ListarRecordatorios -> listarRecordatorios(ctx)
        Orden.QuitarRecordatorios -> Recordatorios.quitarTodos(ctx).let { if (it == 0) "No tenía recordatorios, señor." else "Listo, señor. Quité ${if (it == 1) "el recordatorio" else "los $it recordatorios"}." }
        is Orden.Temporizador -> temporizador(ctx, o.segundos)
        is Orden.Alarma -> alarma(ctx, o.hora, o.minuto)
        is Orden.AbrirApp -> abrir(ctx, o.nombre)
        is Orden.Recordar -> if (Memoria.recordar(ctx, o.dato)) Frases.actualizado() else Frases.anotado()
        is Orden.Consultar -> Memoria.responder(ctx, o.pregunta)?.let { d ->
            val cuando = Memoria.cuando(d.fecha)
            (if (cuando.isEmpty()) "Me dijo: " else "Me lo dijo $cuando: ") + d.texto.trimEnd('.') + ", señor."
        } ?: "No tengo nada anotado sobre eso, señor."
        is Orden.Foto -> foto(ctx, o.selfie)
        is Orden.Computadora -> if (o.encender) {
            if (!com.jarvis.asistente.puente.Puente.encender(ctx)) "No pude abrir la conexión, señor."
            else {
                val dir = com.jarvis.asistente.puente.Puente.direccion(ctx)
                if (dir == null) "Conexión abierta, señor, pero no estoy en ningún Wi‑Fi."
                else if (com.jarvis.asistente.puente.Puente.emparejados(ctx) > 0) "Conexión abierta, señor. En la computadora abra la página de JARVIS."
                else "Conexión abierta, señor. En el navegador de la computadora escriba la dirección que muestra mi aplicación. El código es " +
                    com.jarvis.asistente.puente.Puente.codigo.toCharArray().joinToString(" ") + "."
            }
        } else { com.jarvis.asistente.puente.Puente.apagar(); "Conexión con la computadora cerrada, señor." }
        is Orden.MandarAPc -> mandarAPc(ctx, o)
        is Orden.Gestos -> if (!o.encender) { com.jarvis.asistente.gestos.GestosService.terminar(ctx); "Gestos apagados, señor." }
            else if (!puedeAbrir(ctx)) SIN_PERMISO
            else if (com.jarvis.asistente.puente.Puente.emparejados(ctx) == 0) "Primero empareje la computadora, señor: Ajustes, Computadora."
            else {
                if (!com.jarvis.asistente.puente.Puente.encendido) com.jarvis.asistente.puente.Puente.encender(ctx)
                ctx.startActivity(Intent(ctx, com.jarvis.asistente.gestos.GestosActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                if (com.jarvis.asistente.pantalla.JarvisVoiceService.actual == null)
                    "Acepte el aviso de captura, señor. Para llevar lo que tiene abierto y no solo una foto, elíjame como asistente del teléfono."
                else "Acepte el aviso de captura, señor, y muéstreme la mano."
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
        is Orden.MusicaTecla -> {
            Musica.tecla(ctx, when (o.accion) {
                "siguiente" -> Musica.Tecla.SIGUIENTE; "anterior" -> Musica.Tecla.ANTERIOR
                "pausa" -> Musica.Tecla.PAUSA; else -> Musica.Tecla.SEGUIR
            })
            // «Poné música» sin nada pausado para seguir: se abre la app de música y se le da play.
            if (o.accion == "seguir") Thread {
                Thread.sleep(1500)
                if (!Musica.sonando(ctx) && puedeAbrir(ctx)) Musica.abrirYReproducir(ctx)
            }.start()
            ""
        }
        is Orden.CerrarApp -> cerrar(ctx, o.nombre)
        is Orden.Inicio -> {
            if (!puedeAbrir(ctx)) SIN_PERMISO
            else {
                ctx.startActivity(if (o.jarvis) Intent(ctx, com.jarvis.asistente.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    else Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                ""
            }
        }
        is Orden.MusicaBuscar -> musicaBuscar(ctx, o)
        is Orden.Tele -> tele(ctx, o)
        Orden.ModoNoche -> modoNoche(ctx)
        Orden.BuenosDias -> { quitarModoNoche(ctx); Frases.buenosDias() }
        is Orden.ListaAgregar -> { Lista.agregar(ctx, o.cosas); Frases.anotadoLista() }
        Orden.ListaLeer -> Lista.items(ctx).let { l ->
            when {
                l.isEmpty() -> "La lista está vacía, señor."
                l.size == 1 -> "En la lista solo hay ${l[0].lowercase()}, señor."
                else -> "En la lista hay ${l.size} cosas: " + l.dropLast(1).joinToString(", ") { it.lowercase() } + " y ${l.last().lowercase()}."
            }
        }
        is Orden.ListaQuitar -> if (Lista.quitar(ctx, o.cosa) == 0) "Eso no estaba en la lista, señor." else ""
        Orden.ListaVaciar -> Lista.vaciar(ctx).let { if (it == 0) "La lista ya estaba vacía, señor." else "Lista vaciada, señor." }
        Orden.Buscame -> { buscame(ctx); "Aquí estoy, señor." }
        is Orden.Charla -> o.respuesta
        is OrdenCelular -> AccionesCelular.hacer(ctx, o)
        is Orden.Llamar, is Orden.WhatsApp, is Orden.EnviarImagen -> "Eso necesita su confirmación, señor."
        Orden.Desconocida -> Frases.noSe()
    }

    // ---------------------------------------------------------------- riesgo bajo

    private fun hora(): String {
        val c = Calendar.getInstance()
        return hora(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    /** «Son las 7 y media de la mañana, señor.» (también la usa la voz propia para grabarlas todas). */
    fun hora(h24: Int, m: Int): String {
        val h = if (h24 % 12 == 0) 12 else h24 % 12
        val momento = when (h24) { in 0..5 -> "de la madrugada"; in 6..11 -> "de la mañana"; in 12..19 -> "de la tarde"; else -> "de la noche" }
        val minutos = when (m) { 0 -> " en punto"; 15 -> " y cuarto"; 30 -> " y media"; else -> " y $m" }
        return if (h == 1) "Es la una$minutos $momento, señor." else "Son las $h$minutos $momento, señor."
    }

    fun bateria(n: Int, cargando: Boolean) = "La batería está al $n por ciento${if (cargando) ", y cargando" else ""}, señor."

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
        return ""
    }

    private fun volumen(ctx: Context, o: Orden.Volumen): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        // «Subí el volumen» sin decir «tele»: si el teléfono no está sonando y hace poco usó la tele, va a la tele.
        if (!am.isMusicActive && Tele.usadaReciente(ctx) && Tele.hayEmisor(ctx)) {
            com.jarvis.asistente.util.Registro.anotar(ctx, "Acción", "volumen sin «tele»: va al televisor (se usó hace poco y el teléfono no suena)")
            return tele(ctx, when {
                o.nivel == 0 -> Orden.Tele("silencio")
                o.nivel != null -> Orden.Tele("vol_nivel", o.nivel.coerceIn(0, 60))
                o.delta < 0 -> Orden.Tele("vol_menos", 3)
                else -> Orden.Tele("vol_mas", 3)
            })
        }
        val s = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(s)
        val nuevo = when {
            o.nivel != null -> (o.nivel * max + 50) / 100
            else -> (am.getStreamVolume(s) + o.delta * maxOf(1, max / 6)).coerceIn(0, max)
        }
        am.setStreamVolume(s, nuevo, 0)
        return ""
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

    private fun sinExacta() = "Necesito el permiso de alarmas exactas, señor. Puede darlo en mis ajustes."

    /** Alarma propia de JARVIS (etapa 6): suena con su tono o canción y luego JARVIS lo saluda. */
    private fun alarma(ctx: Context, h: Int, m: Int): String {
        if (!Despertador.puedeExacta(ctx)) return sinExacta()
        val a = Despertador.programar(ctx, h, m)
        return "Alarma ${cuandoHablado(a.cuando)}, señor."
    }

    private fun quitarAlarma(ctx: Context, h: Int?, m: Int?, todas: Boolean): String {
        val n = Despertador.quitar(ctx, h, m, todas)
        return when {
            n == 0 && Despertador.lista(ctx).isEmpty() -> "No tengo alarmas suyas programadas, señor. Si la creó en la app Reloj, deberá quitarla allí."
            n == 0 -> "No tengo ninguna alarma a esa hora, señor."
            todas -> "Listo, señor. Quité ${if (n == 1) "la alarma" else "las $n alarmas"}."
            h != null -> "Quité la alarma de ${horaHablada(h, m ?: 0)}, señor."
            else -> "Quité la próxima alarma, señor."
        }
    }

    private fun listarAlarmas(ctx: Context): String {
        val l = Despertador.lista(ctx)
        if (l.isEmpty()) return "No tiene alarmas mías programadas, señor."
        val partes = l.take(5).map { (if (it.respaldo) "la de respaldo " else "") + cuandoHablado(it.cuando) }
        return if (l.size == 1) "Tiene una alarma ${partes[0]}, señor." else "Tiene ${l.size} alarmas: ${partes.joinToString("; ")}."
    }

    private fun recordatorio(ctx: Context, o: Orden.Recordatorio): String {
        if (!Despertador.puedeExacta(ctx)) return sinExacta()
        Recordatorios.crear(ctx, o.cuando, o.texto)
        val falta = o.cuando - System.currentTimeMillis()
        return if (falta < 3 * 3600_000L) "Se lo recordaré en ${duracionHablada(((falta + 30_000) / 60_000 * 60).toInt().coerceAtLeast(60))}, señor."
            else "Se lo recordaré ${cuandoHablado(o.cuando)}, señor."
    }

    private fun listarRecordatorios(ctx: Context): String {
        val l = Recordatorios.lista(ctx)
        if (l.isEmpty()) return "No tiene recordatorios pendientes, señor."
        return (if (l.size == 1) "Tiene un recordatorio: " else "Tiene ${l.size} recordatorios: ") +
            l.take(5).joinToString("; ") { "${cuandoHablado(it.cuando)}, ${it.texto}" } + "."
    }

    /** «para hoy a las 7 de la tarde», «para mañana a las 7 de la mañana», «para el jueves a las…». */
    fun cuandoHablado(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val hoy = Calendar.getInstance()
        val dias = ((c.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 12) }.timeInMillis -
            (hoy.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 12) }.timeInMillis + 43_200_000) / 86_400_000
        val dia = when (dias) {
            0L -> "para hoy"
            1L -> "para mañana"
            else -> "para el " + c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale("es", "AR"))
        }
        return "$dia a ${horaHablada(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))}"
    }

    /** App instalada cuyo nombre se parece a [nombre]. */
    private fun buscarApp(ctx: Context, nombre: String): android.content.pm.ResolveInfo? {
        val pm = ctx.packageManager
        val buscado = Interprete.normalizar(nombre).replace(" ", "")
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it to Interprete.normalizar(it.loadLabel(pm).toString()).replace(" ", "") }
        return (apps.firstOrNull { it.second == buscado }
            ?: apps.filter { it.second.startsWith(buscado) || buscado.startsWith(it.second) }.minByOrNull { it.second.length }
            ?: apps.filter { it.second.contains(buscado) }.minByOrNull { it.second.length })?.first
    }

    /**
     * Cerrar apps sin accesibilidad: se va a la pantalla de inicio (la app queda en segundo plano) y se le pide a
     * Android que la saque de la memoria. La música se pausa antes, porque mientras suena Android no la deja cerrar.
     * No la quita de la lista de recientes: eso solo lo puede hacer el señor o una app con accesibilidad.
     */
    private fun cerrar(ctx: Context, nombre: String?): String {
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        val pm = ctx.packageManager
        val paquetes: List<String> = when {
            nombre == null -> pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.distinct().filter { it != ctx.packageName }
            nombre.isEmpty() -> listOfNotNull(ultimaAbierta)
            else -> listOf((buscarApp(ctx, nombre) ?: return "No encontré esa aplicación, señor.").activityInfo.packageName)
        }
        if (paquetes.any { it in setOf(Musica.SPOTIFY, Musica.YT_MUSIC, Musica.YOUTUBE) } && Musica.sonando(ctx)) Musica.tecla(ctx, Musica.Tecla.PAUSA)
        ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(800)
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        var n = 0
        for (p in paquetes) try { am.killBackgroundProcesses(p); n++ } catch (_: Exception) {}
        Registro.anotar(ctx, PARTE, "cerrar app: ${if (nombre == null) "todas ($n)" else "1"}")
        return ""
    }

    @Volatile private var ultimaAbierta: String? = null

    private fun abrir(ctx: Context, nombre: String): String {
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        val pm = ctx.packageManager
        val elegida = buscarApp(ctx, nombre) ?: return "No encontré esa aplicación, señor."
        val info = elegida.activityInfo
        ultimaAbierta = info.packageName
        if (info.packageName == ctx.packageName) return "Ya estoy abierto, señor."
        val i = pm.getLaunchIntentForPackage(info.packageName) ?: return "No puedo abrir esa aplicación, señor."
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ""
    }

    // ---------------------------------------------------------------- música, tele, noche, buscar

    private fun musicaBuscar(ctx: Context, o: Orden.MusicaBuscar): String {
        if (!puedeAbrir(ctx)) return SIN_PERMISO
        val pedida = Musica.paqueteDe(o.app)
        if (pedida != null && !Musica.instalada(ctx, pedida)) return "No encuentro ${o.app} en el teléfono, señor."
        val usada = Musica.buscar(ctx, o.busqueda, o.app) ?: return "No tengo Spotify ni YouTube para buscar música, señor."
        // A veces la app abre el resultado pero no arranca sola: si a los 4 s no suena nada, se le da play.
        if (usada != Musica.YOUTUBE) Thread {
            Thread.sleep(4000)
            if (!Musica.sonando(ctx)) { Musica.tecla(ctx, Musica.Tecla.SEGUIR); Registro.anotar(ctx, PARTE, "buscar música: no arrancó sola, le di play") }
        }.start()
        Registro.anotar(ctx, PARTE, "buscar música: enviada a ${when (usada) { Musica.SPOTIFY -> "Spotify"; Musica.YT_MUSIC -> "YouTube Music"; else -> "YouTube" }}")
        return ""
    }

    private fun tele(ctx: Context, o: Orden.Tele): String {
        if (!Tele.hayEmisor(ctx)) return "Este teléfono no tiene emisor infrarrojo, señor."
        if (o.canal != null) { Tele.canal(ctx, o.canal); return "" }
        if (o.tecla == "vol_nivel") { Tele.volumen(ctx, o.veces); return "" }
        val t = when (o.tecla) {
            "vol_mas" -> Tele.Tecla.VOL_MAS; "vol_menos" -> Tele.Tecla.VOL_MENOS; "silencio" -> Tele.Tecla.SILENCIO
            "canal_mas" -> Tele.Tecla.CANAL_MAS; "canal_menos" -> Tele.Tecla.CANAL_MENOS; "fuente" -> Tele.Tecla.FUENTE
            "netflix" -> Tele.Tecla.NETFLIX; "youtube" -> Tele.Tecla.YOUTUBE
            "arriba" -> Tele.Tecla.ARRIBA; "abajo" -> Tele.Tecla.ABAJO; "izquierda" -> Tele.Tecla.IZQUIERDA; "derecha" -> Tele.Tecla.DERECHA
            "ok" -> Tele.Tecla.OK; "atras" -> Tele.Tecla.ATRAS; "inicio" -> Tele.Tecla.INICIO
            else -> Tele.Tecla.ENCENDER
        }
        Tele.enviar(ctx, t, o.veces)
        return ""
    }

    /** «Buenas noches»: no molestar (si hay permiso), pausa la música y dice la próxima alarma. */
    private fun modoNoche(ctx: Context): String {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        val dnd = nm.isNotificationPolicyAccessGranted
        if (dnd) {
            nm.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit().putBoolean("noche_dnd", true).apply()
        }
        if (Musica.sonando(ctx)) Musica.tecla(ctx, Musica.Tecla.PAUSA)
        try { linterna(ctx, false) } catch (_: Exception) {}
        Registro.anotar(ctx, PARTE, "modo noche: ${if (dnd) "no molestar activado" else "sin permiso de no molestar"}")
        val prox = Despertador.lista(ctx).filter { it.cuando > System.currentTimeMillis() }.minByOrNull { it.cuando }
        val alarma = if (prox != null) " Su alarma está ${cuandoHablado(prox.cuando)}." else " No tiene alarmas mías para mañana."
        return Frases.buenasNoches() + alarma
    }

    /** Deshace el no molestar que puso el modo noche (al despertar o con «buenos días»). */
    fun quitarModoNoche(ctx: Context) {
        val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
        if (!p.getBoolean("noche_dnd", false)) return
        p.edit().putBoolean("noche_dnd", false).apply()
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
        Registro.anotar(ctx, PARTE, "modo noche: no molestar desactivado")
    }

    /** Suena fuerte (tono de alarma) unos 12 s para encontrar el teléfono; después deja el volumen como estaba. */
    private fun buscame(ctx: Context) {
        Thread {
            val am = ctx.getSystemService(AudioManager::class.java)
            val antes = am.getStreamVolume(AudioManager.STREAM_ALARM)
            var mp: android.media.MediaPlayer? = null
            try {
                Thread.sleep(1800) // que primero se oiga «Aquí estoy, señor»
                val uri = android.media.RingtoneManager.getActualDefaultRingtoneUri(ctx, android.media.RingtoneManager.TYPE_ALARM)
                    ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
                mp = android.media.MediaPlayer().apply {
                    setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    setDataSource(ctx, uri); isLooping = true; prepare(); start()
                }
                Thread.sleep(12_000)
            } catch (e: Exception) {
                Registro.anotar(ctx, PARTE, "buscar teléfono: ERROR ${e.javaClass.simpleName}")
            } finally {
                try { mp?.stop(); mp?.release() } catch (_: Exception) {}
                am.setStreamVolume(AudioManager.STREAM_ALARM, antes, 0)
            }
        }.start()
    }

    /** 7:30 → «las 7 y media de la mañana»; 13:00 → «la una de la tarde». */
    fun horaHablada(h: Int, m: Int): String {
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
