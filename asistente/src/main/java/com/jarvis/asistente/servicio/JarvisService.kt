package com.jarvis.asistente.servicio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.quicksettings.TileService
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.cerebro.Cerebro
import com.jarvis.asistente.cerebro.Gemini
import com.jarvis.asistente.clima.Clima
import com.jarvis.asistente.ordenes.Acciones
import com.jarvis.asistente.ordenes.Frases
import com.jarvis.asistente.ordenes.Interprete
import com.jarvis.asistente.ordenes.Cadena
import com.jarvis.asistente.ordenes.Orden
import com.jarvis.asistente.ordenes.OrdenCelular
import com.jarvis.asistente.ordenes.Riesgo
import com.jarvis.asistente.util.Registro
import com.jarvis.asistente.voz.Detector
import com.jarvis.asistente.voz.Habla
import com.jarvis.asistente.voz.NombreEnLibre
import com.jarvis.asistente.voz.Oido
import com.jarvis.asistente.voz.Recorte
import com.jarvis.asistente.voz.VozDueno
import kotlin.concurrent.thread

/**
 * Servicio de escucha de JARVIS (etapa 2): el micrófono pasa cada bloque de audio al detector
 * «Jarvis». Al detectarlo, cierra su micrófono, abre el reconocedor sin conexión, repite en voz
 * alta lo que entendió y vuelve a escuchar. El audio se descarta al instante y nunca se guarda;
 * lo entendido queda solo en memoria (para mostrarlo en pantalla) y no se anota en el registro.
 */
class JarvisService : Service() {
    private val parte = "Escucha"
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var leyendo = false
    private var hilo: Thread? = null
    private var bloquesEnLatido = 0L
    private var oido: Oido? = null
    private var pitido: ToneGenerator? = null
    private var ultimaDeteccion = 0L
    @Volatile private var saludosPedidos = false
    private var ultimaCharla = 0L
    /** Escucha continua: después del primer «Jarvis» desde que se encendió, ya no hace falta repetirlo. */
    private var sesionAbierta = false
    /** Escuchando sin «Jarvis» entre conversaciones: solo se hacen órdenes claras, lo demás se ignora callado. */
    private var libre = false
    /** JARVIS está hablando por su cuenta (recordatorio, comentario, rutina): no se reabre el reconocedor. */
    private var hablaPropia = false
    /** «Jarvis» sonó dudoso: se decide quién es con la primera orden. */
    private var dudosa = false
    private var ultimaVozSegura = 0L
    /** Detector de «Jarvis» para la escucha continua (el otro se cierra con su micrófono). */
    private var detectorLibre: Detector? = null
    private var fallosLibre = 0
    private var fallosMicrofono = 0
    private var ultimoExtrano = 0L
    private var comentarios: Comentarios? = null
    private var vigiaAuricular: android.media.AudioDeviceCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACCION_APAGAR -> { apagar(intent.getStringExtra(EXTRA_ORIGEN) ?: "desde la notificación"); return START_NOT_STICKY }
            ACCION_PAUSAR -> { pausar(); return START_NOT_STICKY }
            ACCION_REANUDAR -> { reanudar(); return START_NOT_STICKY }
            ACCION_RECORDAR -> { if (activo) recordar(intent.getStringExtra(EXTRA_TEXTO) ?: ""); return START_NOT_STICKY }
            ACCION_DECIR -> { if (activo) comentar(listOf(intent.getStringExtra(EXTRA_TEXTO) ?: "").filter { it.isNotBlank() }); return START_NOT_STICKY }
        }
        if (intent?.action == ACCION_RUTINA) { if (activo) correrRutina(intent.getStringExtra(EXTRA_TEXTO) ?: ""); return START_NOT_STICKY }
        val atenderYa = intent?.action == ACCION_ATENDER
        val despertarAhora = intent?.action == ACCION_DESPERTAR
        val esRespaldo = intent?.getBooleanExtra(EXTRA_RESPALDO, false) ?: false
        if (activo) {
            if (despertarAhora) rutinaDespertar(esRespaldo)
            if (atenderYa) atenderBoton()
            return START_NOT_STICKY
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Registro.anotar(this, parte, "ERROR: falta el permiso de micrófono; no se enciende")
            stopSelf()
            return START_NOT_STICKY
        }
        crearCanal()
        try {
            startForeground(NOTIF, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            // Android no deja abrir el micrófono si la app no se arrancó desde algo visible.
            Registro.anotar(this, parte, "ERROR al encender: ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        activo = true
        microfonoPausado = false
        atendiendo = false
        sesionAbierta = false
        libre = false
        dudosa = false
        oido = Oido(this)
        pitido = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) } catch (_: Exception) { null }
        abrirMicrofono()
        Registro.anotar(this, parte, "ENCENDIDA. ${bateria()}")
        Vigia.encendida(this)
        handler.postDelayed(latido, LATIDO_MS)
        handler.removeCallbacks(revisarCerebro)
        handler.postDelayed(revisarCerebro, 60_000)
        vigiaAuricular = com.jarvis.asistente.voz.Auricular.vigilar(this, handler) { conectado -> alCambiarAuricular(conectado) }
        comentarios = Comentarios(this, handler, { activo && (!atendiendo || libre) && !microfonoPausado }) { comentar(it) }.also { it.iniciar() }
        avisarCambio()
        if (despertarAhora) handler.postDelayed({ rutinaDespertar(esRespaldo) }, 300)
        if (atenderYa) handler.postDelayed({ atenderBoton() }, 300)
        registerReceiver(alCargar, android.content.IntentFilter(Intent.ACTION_POWER_CONNECTED), Context.RECEIVER_NOT_EXPORTED)
        registerReceiver(pantallaGestos, android.content.IntentFilter().apply { addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_OFF) }, Context.RECEIVER_NOT_EXPORTED)
        // Si ya está desbloqueado al encender JARVIS, los gestos quedan listos enseguida.
        if (!getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked &&
            getSystemService(android.os.PowerManager::class.java).isInteractive) handler.postDelayed({ com.jarvis.asistente.gestos.GestosService.autoIniciar(this) }, 3_000)
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun abrirMicrofono() {
        if (leyendo) return
        val tam = maxOf(AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 2560 * 2)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, tam * 2)
        } catch (e: Exception) {
            reintentarMicrofono("no se pudo abrir (${e.message})"); return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            reintentarMicrofono("no se pudo inicializar (¿otra app lo usa?)"); return
        }
        leyendo = true
        hilo = thread(name = "jarvis-microfono") {
            // Modo «siempre por el auricular»: «Jarvis» se escucha con el micrófono del auricular Bluetooth.
            if (com.jarvis.asistente.voz.Auricular.corresponde(this, enConversacion = false) && com.jarvis.asistente.voz.Auricular.abrir(this)) {
                com.jarvis.asistente.voz.Auricular.entrada(this)?.let { rec.setPreferredDevice(it) }
            } else {
                if (!atendiendo) com.jarvis.asistente.voz.Auricular.soltar(this)
                // Con un auricular conectado, Android a veces da el micrófono del auricular (mudo sin modo llamada):
                // se pide expresamente el del teléfono.
                getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { rec.setPreferredDevice(it) }
            }
            val diagnosticar = com.jarvis.asistente.voz.Auricular.conectado(this)
            Registro.anotar(this, parte, "Cargando el detector…")
            val detector = try { Detector(this).also { Registro.anotar(this, parte, "Detector listo") } } catch (e: Throwable) {
                Registro.anotar(this, parte, "ERROR al cargar el detector: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            if (!saludosPedidos) {
                saludosPedidos = true
                thread(name = "jarvis-saludos") {
                    Registro.anotar(this, parte, "Preparando saludos con la voz Dave…")
                    val ok = Habla.prepararSaludos(this)
                    Registro.anotar(this, parte, if (ok) "Saludos listos" else "Saludos no disponibles (se usará el pitido)")
                }
            }
            val buf = ShortArray(Detector.BLOQUE) // 80 ms a 16 kHz
            var detectado = false
            var soloDueno = false
            val reciente = Recorte()
            var falla: String? = if (detector == null) "no cargó el detector" else null
            var malas = 0
            var mudos = 0
            if (falla != null) leyendo = false
            var faltan = -1 // bloques que se siguen grabando tras detectar, para tener la palabra entera
            try {
                rec.startRecording()
                var diagBloques = if (diagnosticar) 50 else 0 // ~4 s
                var diagPico = 0
                while (leyendo) {
                    var leidos = 0
                    while (leidos < buf.size && leyendo) {
                        val n = rec.read(buf, leidos, buf.size - leidos)
                        if (n <= 0) break
                        leidos += n
                    }
                    if (leidos < buf.size) {
                        // El micrófono murió (otra app, cambio de audio): sin esto quedaba sordo sin avisar.
                        if (leyendo && ++malas >= 25) { falla = "dejó de dar audio"; leyendo = false } else Thread.sleep(20)
                        continue
                    }
                    malas = 0
                    // Silencio digital exacto: Android se lo dio a otra app o lo bloqueó.
                    if (buf.all { it.toInt() == 0 }) {
                        if (++mudos == MUDOS_AVISO) Registro.anotar(this, parte, "Micrófono en silencio total: lo usa otra app o está bloqueado")
                        if (mudos >= MUDOS_REABRIR) { falla = "30 s en silencio total"; leyendo = false; continue }
                    } else {
                        if (mudos >= MUDOS_AVISO) Registro.anotar(this, parte, "El micrófono volvió a dar audio")
                        mudos = 0; fallosMicrofono = 0
                    }
                    bloques++
                    if (diagBloques > 0) {
                        for (v in buf) { val a = kotlin.math.abs(v.toInt()); if (a > diagPico) diagPico = a }
                        if (--diagBloques == 0) {
                            val tipo = when (rec.routedDevice?.type) {
                                android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC -> "del teléfono"
                                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "del auricular (SCO)"
                                android.media.AudioDeviceInfo.TYPE_BLE_HEADSET -> "del auricular (LE Audio)"
                                null -> "desconocido"
                                else -> "tipo ${rec.routedDevice?.type}"
                            }
                            val db = if (diagPico > 0) (20 * kotlin.math.log10(diagPico / 32768.0)).toInt() else -99
                            Registro.anotar(this, parte, "Micrófono en uso: $tipo · volumen máximo en 4 s: $db dBFS${if (diagPico == 0) " (¡silencio total!)" else ""}")
                        }
                    }
                    reciente.agregar(buf)
                    if (faltan > 0) { if (--faltan == 0) leyendo = false; continue }
                    val puntaje = detector?.procesar(buf) ?: 0f
                    val ahora = System.currentTimeMillis()
                    if (puntaje >= Detector.UMBRAL && ahora - ultimaDeteccion > 2000) {
                        ultimaDeteccion = ahora
                        detecciones++
                        Registro.anotar(this, parte, "«Jarvis» detectado (puntaje ${"%.2f".format(puntaje)}, pantalla ${pantalla()})")
                        detectado = true
                        soloDueno = VozDueno.activa(this)
                        if (soloDueno) faltan = BLOQUES_COLA else leyendo = false
                    }
                }
            } catch (e: Exception) {
                falla = "${e.javaClass.simpleName}: ${e.message}"
                leyendo = false
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
                detector?.close()
            }
            falla?.let { m -> handler.post { hilo = null; reintentarMicrofono(m) }; return@thread }
            if (!detectado) return@thread
            val quien = if (soloDueno) VozDueno.quienLlamo(this, reciente.audio()) else null
            if (quien != null) Registro.anotar(this, parte, "Voz: ${describir(quien)}")
            handler.post {
                if (quien?.quien == VozDueno.Quien.NO) recibirExtrano() else atender(dudosa = quien?.quien == VozDueno.Quien.DUDA)
            }
        }
    }

    /** Vuelve a abrir el micrófono si falló, cada vez con más espera (5 s, 10 s… hasta 1 min). */
    private fun reintentarMicrofono(motivo: String) {
        val espera = (5_000L * ++fallosMicrofono).coerceAtMost(60_000)
        if (fallosMicrofono <= 3 || fallosMicrofono % 10 == 0)
            Registro.anotar(this, parte, "ERROR del micrófono: $motivo; reintento en ${espera / 1000} s (falla $fallosMicrofono)")
        handler.removeCallbacks(reabrir)
        handler.postDelayed(reabrir, espera)
    }

    private val reabrir = Runnable { if (activo && !atendiendo && !microfonoPausado) abrirMicrofono() }

    /** En la escucha continua dijo solo «Jarvis»: se corta el reconocedor y se lo atiende como siempre. */
    private fun llamadoEnLibre(audio: ShortArray) {
        val quien = if (VozDueno.activa(this)) VozDueno.quienLlamo(this, audio) else null
        handler.post {
            if (!activo || !libre) return@post
            Registro.anotar(this, parte, "«Jarvis» detectado en la escucha continua" + (quien?.let { ". Voz: ${describir(it)}" } ?: ""))
            detecciones++
            oido?.cancelar()
            if (quien?.quien == VozDueno.Quien.NO) recibirExtrano() else atender(dudosa = quien?.quien == VozDueno.Quien.DUDA)
        }
    }

    /** Detector para la escucha continua; se carga una vez y queda. */
    private fun nombreEnLibre(): NombreEnLibre? = try {
        NombreEnLibre(detectorLibre ?: Detector(this).also { detectorLibre = it }) { llamadoEnLibre(it) }
    } catch (e: Throwable) { Registro.anotar(this, parte, "ERROR al cargar el detector en la escucha continua: ${e.javaClass.simpleName}"); null }

    /** Después de «Jarvis»: «Sí, señor», reconocedor, respuesta en voz alta y vuelta a escuchar. */
    private fun atender(dudosa: Boolean = false) {
        hilo = null
        if (!activo) return
        atendiendo = true
        libre = false
        this.dudosa = dudosa
        if (!dudosa) ultimaVozSegura = System.currentTimeMillis()
        abrirSesion()
        avisarCambio()
        // El cerebro local empieza a cargar mientras JARVIS saluda; cada «Jarvis» es una charla nueva.
        Cerebro.nuevaCharla()
        // Con Gemini activo y conexión, Gemma solo se carga si Gemini falla (ahorra ~2 GB y batería).
        if (!(Gemini.activo(this) && Gemini.conInternet(this)) || Gemini.fallaReciente()) Cerebro.precargar(this)
        // En lugar del pitido, JARVIS contesta «Sí, señor» (o similar) con la voz Dave.
        // El reconocedor se abre recién cuando termina de hablar, para no escucharse a sí mismo.
        thread(name = "jarvis-saludo") {
            // Si hace más de 2 horas que no se habla con JARVIS, saluda según la hora del día.
            val ahora = System.currentTimeMillis()
            val largo = ahora - ultimaCharla > 2 * 60 * 60_000L
            // Auricular Bluetooth: la charla sigue por el auricular (micrófono y voz).
            if (com.jarvis.asistente.voz.Auricular.corresponde(this, enConversacion = true)) com.jarvis.asistente.voz.Auricular.abrir(this)
            Habla.asegurarVolumen(this)
            val dijo = try {
                if (largo) Habla.preparada(Frases.saludoDelMomento()) else Habla.saludo()
            } catch (_: Exception) { false }
            if (!dijo) { pitido?.startTone(ToneGenerator.TONE_PROP_BEEP, 120); Thread.sleep(150) }
            Registro.anotar(this, parte, if (dijo) "Saludo dicho en ${System.currentTimeMillis() - ahora} ms (${Habla.salida}, volumen ${Habla.volumen(this)})" else "Saludo no disponible: suena el pitido")
            ultimaCharla = ahora
            handler.post { escucharOrden(seguimiento = false) }
            // Si Dave se descargó después de encender la escucha, se preparan los saludos para la próxima.
            if (!dijo) Habla.prepararSaludos(this)
        }
    }

    /** Con la escucha continua: desde acá ya no hace falta «Jarvis». Solo la abre una voz reconocida (si se pide). */
    private fun abrirSesion() {
        if (dudosa || sesionAbierta || !continuaAhora()) return
        sesionAbierta = true
        Registro.anotar(this, parte, "Escucha continua: ya no hace falta decir «Jarvis» hasta apagarlo")
    }

    /**
     * La escucha continua hace órdenes sin «Jarvis». Si solo debe obedecer al señor y este teléfono no deja
     * revisar la voz de cada orden, no se usa: cualquiera podría darlas.
     */
    private fun continuaAhora() = continua(this) && (!VozDueno.activa(this) || VozDueno.revisaOrdenes(this))

    private fun describir(r: VozDueno.Resultado) = when (r.quien) {
        VozDueno.Quien.SI -> "reconocida"
        VozDueno.Quien.NO -> "ajena"
        VozDueno.Quien.DUDA -> "dudosa"
    } + (r.parecido?.let { " (parecido ${"%.2f".format(it)})" } ?: " (muy poca voz)")

    /** Otra persona dijo «Jarvis»: la saluda y no la atiende. */
    private fun recibirExtrano() {
        hilo = null
        if (!activo) return
        atendiendo = true
        libre = false
        avisarCambio()
        ultimoExtrano = System.currentTimeMillis()
        terminarConversacion(Frases.extrano())
    }

    /**
     * ¿La orden la dio otra persona? Si es así, la contesta (o la ignora) y devuelve true.
     * Se llama desde un hilo de trabajo. Las muy cortas («pará») valen si se lo reconoció hace poco.
     */
    private fun esOrdenAjena(audio: ShortArray?, nombrado: Boolean, eraLibre: Boolean): Boolean {
        // Sin audio propio no hay con qué comparar: vale haber reconocido a quien dijo «Jarvis».
        if (audio == null || !VozDueno.activa(this)) return false
        val r = VozDueno.quienOrdeno(this, audio)
        val ahora = System.currentTimeMillis()
        Registro.anotar(this, parte, "Voz de la orden: ${describir(r)}")
        val propia = when (r.quien) {
            VozDueno.Quien.SI -> { ultimaVozSegura = ahora; true }
            VozDueno.Quien.NO -> false
            VozDueno.Quien.DUDA -> ahora - ultimaVozSegura < VOZ_SEGURA_MS
        }
        if (propia) { handler.post { dudosa = false; abrirSesion() }; return false }
        // En una charla de fondo no se repite el saludo a cada frase.
        val saludar = nombrado || (!eraLibre && ahora - ultimoExtrano > 60_000)
        handler.post {
            if (!activo || !atendiendo) return@post
            when {
                dudosa -> { ultimoExtrano = ahora; dudosa = false; terminarConversacion(Frases.extrano()) }
                saludar -> { ultimoExtrano = ahora; if (eraLibre) terminarConversacion(Frases.extrano()) else hablarYSeguir(Frases.extrano(), seguir = true) }
                eraLibre -> escucharOrden(true, Long.MAX_VALUE)
                else -> escucharOrden(true)
            }
        }
        return true
    }

    /**
     * Escucha una orden. Después de cumplirla vuelve a escuchar sin necesidad de decir «Jarvis»
     * (modo conversación), hasta que el usuario se despide («gracias», «eso es todo»…) o hay
     * 15 segundos sin oír una orden ([SILENCIO_FIN_MS]), y entonces se retira sin decir nada.
     */
    private fun escucharOrden(seguimiento: Boolean, limite: Long = System.currentTimeMillis() + SILENCIO_FIN_MS) {
        if (!activo || !atendiendo || hablaPropia) return
        enConversacion = seguimiento
        avisarCambio()
        val o = oido ?: return
        val propio = VozDueno.revisaOrdenes(this) && (VozDueno.activa(this) || libre)
        val nombre = if (propio && libre) nombreEnLibre() else null
        o.escuchar(audioPropio = propio, alOir = nombre) { texto, error, ms ->
            if (!activo || !atendiendo) return@escuchar
            if (o.fuenteFallo && VozDueno.revisaOrdenes(this)) {
                VozDueno.setRevisaOrdenes(this, false)
                Registro.anotar(this, parte, "ERROR: el reconocedor dejó de aceptar el audio de JARVIS; desde ahora solo se reconoce quién dice «Jarvis»")
                if (libre && VozDueno.activa(this)) { terminarConversacion(null); return@escuchar }
            }
            if (texto.isNullOrBlank()) {
                // Sin texto (silencio, ruido o un error del reconocedor como el 11): JARVIS no dice nada.
                // Vuelve a escuchar en silencio hasta cumplir 15 s sin oír una orden; después se retira callado.
                if (error != android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT &&
                    error != android.speech.SpeechRecognizer.ERROR_NO_MATCH) {
                    fallos++
                    Registro.anotar(this, parte, "Reconocedor sin texto: ${Oido.describir(error ?: 0)} ($ms ms); sigo escuchando en silencio")
                }
                val callado = error == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == android.speech.SpeechRecognizer.ERROR_NO_MATCH
                fallosLibre = if (libre && !callado) fallosLibre + 1 else 0
                if (libre && fallosLibre >= MAX_FALLOS_LIBRE) {
                    // El reconocedor no anda: seguir así sería quedar sordo. El detector no depende de él.
                    Registro.anotar(this, parte, "Escucha continua en pausa: el reconocedor falló $fallosLibre veces seguidas; diga «Jarvis»")
                    fallosLibre = 0
                    sesionAbierta = false
                    terminarConversacion(null)
                    return@escuchar
                }
                if (libre && musicaSonando()) {
                    // Con música o video sonando no se escucha libre (sería tomar ese audio como órdenes): vuelve «Jarvis».
                    Registro.anotar(this, parte, "Escucha continua en pausa: hay audio sonando; vuelve a hacer falta «Jarvis»")
                    terminarConversacion(null, esperarAudio = true)
                    return@escuchar
                }
                if (libre || System.currentTimeMillis() < limite) {
                    // Pausa breve: algunos errores (11) aparecen si el reconocedor se reabre al instante.
                    handler.postDelayed({ escucharOrden(seguimiento, limite) }, 400)
                    return@escuchar
                }
                Registro.anotar(this, parte, if (seguimiento) "Fin de la conversación por silencio" else "Silencio después del saludo")
                terminarConversacion(null)
                return@escuchar
            }
            fallosLibre = 0
            frasesEntendidas++
            ultimaFrase = texto
            ultimaCharla = System.currentTimeMillis()
            val palabras = texto.split(Regex("\\s+")).size
            Registro.anotar(this, parte, "Orden escuchada${if (seguimiento) " (conversación)" else ""}: $palabras palabras en $ms ms (el texto no se guarda)")
            avisarCambio()
            val eraLibre = libre
            val audio = o.ultimoAudio
            if (eraLibre && Interprete.soloNombre(texto)) {
                // Dijo solo «Jarvis» (aunque el reconocedor lo haya escrito a su manera).
                if (audio != null) thread(name = "jarvis-nombre") { llamadoEnLibre(audio) } else atender()
                return@escuchar
            }
            thread(name = "jarvis-accion") {
                // Una frase puede traer varias órdenes (o el nombre de una rutina): la última sigue el camino de siempre.
                val todas = Cadena.ordenes(this, texto)
                var orden = todas.last()
                if (eraLibre) {
                    // Sin «Jarvis» de por medio puede ser una charla con otra persona o la tele: solo órdenes claras.
                    val nombrado = nombre?.nombrado == true || Interprete.nombrado(texto)
                    val ignorar = !nombrado && (orden is Orden.Desconocida || orden is Orden.Consultar || orden is Orden.Despedida || orden is Orden.Cancelar)
                    if (ignorar) {
                        handler.post { Registro.anotar(this, parte, "Escucha continua: frase sin orden, ignorada"); escucharOrden(true) }
                        return@thread
                    }
                }
                if (esOrdenAjena(audio, nombre?.nombrado == true || Interprete.nombrado(texto), eraLibre)) return@thread
                if (eraLibre) {
                    handler.post { libre = false }
                }
                val previas = todas.dropLast(1)
                val dichoPrevio = hacerPrevias(previas)
                if (!activo || !atendiendo) return@thread
                // Pregunta sobre la memoria sin dato que la conteste: mejor que la piense el cerebro.
                if (orden is Orden.Consultar && (Cerebro.disponible(this) || Gemini.activo(this)) &&
                    com.jarvis.asistente.memoria.Memoria.responder(this, texto) == null) orden = Orden.Desconocida
                if (orden is Orden.Desconocida && (Cerebro.disponible(this) || Gemini.activo(this))) {
                    // Las reglas no la entendieron: se la pasa a Gemma.
                    if (!Cerebro.cargado && !Gemini.activo(this)) try { Habla.decir(this, Frases.unMomento()) } catch (_: Exception) {}
                    val bloqueado = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
                    orden = try { Cerebro.pensar(this, texto, bloqueado) } catch (e: Throwable) {
                        Registro.anotar(this, parte, "ERROR del cerebro: ${e.javaClass.simpleName}: ${e.message}")
                        Orden.Desconocida
                    }
                }
                ultimaAccion = orden.tipo
                if (dichoPrevio.isNotEmpty()) try { Habla.decir(this, dichoPrevio) } catch (_: Exception) {}
                if (orden is OrdenCelular.Dictar || orden is OrdenCelular.SeguirDocumento || orden is OrdenCelular.CrearRutina) { abrirModo(orden); return@thread }
                if (orden.riesgo == Riesgo.ALTO) {
                    // Llamar / WhatsApp: se pregunta y solo se hace con un «sí».
                    when (val prep = Acciones.preparar(this, orden)) {
                        is Acciones.Preparacion.Respuesta -> handler.post { hablarYSeguir(prep.texto, seguir = true) }
                        is Acciones.Preparacion.Pregunta -> preguntarConfirmacion(prep, orden.tipo)
                    }
                    return@thread
                }
                val dicho = Acciones.ejecutar(this, orden)
                val cierra = orden is Orden.Despedida || orden is Orden.Cancelar || orden is Orden.ModoNoche || orden is Orden.Buscame
                // Órdenes que ponen sonido (música, tele, apps): JARVIS se retira para no escuchar ese audio como si fueran órdenes.
                val retira = (previas + orden).any { seRetira(it) }
                handler.post {
                    when {
                        orden is Orden.Apagar -> thread(name = "jarvis-apagar") {
                            try { Habla.decir(this, dicho) } catch (_: Exception) {}
                            handler.post { apagar("por voz") }
                        }
                        cierra -> { Registro.anotar(this, parte, "Fin de la conversación (${orden.tipo})"); terminarConversacion(dicho.ifEmpty { null }) }
                        dicho.isEmpty() && retira -> { Registro.anotar(this, parte, "Hecho en silencio; fin de la conversación"); terminarConversacion(null) }
                        dicho.isEmpty() -> { Registro.anotar(this, parte, "Hecho en silencio"); escucharOrden(true) }
                        // Dejó algo listo en otra app («Está lista en Instagram»). Si no pudo, sigue la charla.
                        orden is OrdenCelular.PublicarImagen || orden is OrdenCelular.PublicarTexto -> { Registro.anotar(this, parte, "Fin de la conversación (${orden.tipo})"); terminarConversacion(dicho) }
                        else -> hablarYSeguir(dicho, seguir = true)
                    }
                }
            }
        }
    }

    /**
     * Confirmación de riesgo alto: dice la pregunta («¿Llamo a María López, señor?») y escucha una vez.
     * Solo un «sí» claro (sí, dale, confirmo…) ejecuta; cualquier otra cosa o el silencio cancela.
     * Se llama desde un hilo de trabajo.
     */
    private fun preguntarConfirmacion(prep: Acciones.Preparacion.Pregunta, tipo: String) {
        val pregunta = prep.pregunta ?: return ejecutarConfirmada(prep, tipo)
        try { Habla.decir(this, pregunta) } catch (_: Exception) {}
        handler.post {
            if (!activo || !atendiendo) return@post
            val o = oido ?: return@post
            o.escuchar { texto, _, _ ->
                if (!activo || !atendiendo) return@escuchar
                val t = Interprete.normalizar(texto ?: "")
                val si = t.isNotEmpty() && !Regex("\\bno\\b").containsMatchIn(t) &&
                    Regex("^(?:jarvis )?(si|sii|sip|dale|ok|okay|okey|claro|confirmo|confirmado|correcto|exacto|adelante|hacelo|hagalo|" +
                        "llama|llamalo|llamala|llamar|manda|mandalo|mandala|prepara|preparalo|abri|abrilo|perfecto|de acuerdo|afirmativo|por favor)\\b").containsMatchIn(t)
                if (!si) {
                    Registro.anotar(this, parte, "$tipo: cancelada (${if (t.isEmpty()) "sin respuesta" else "no dijo «sí»"})")
                    hablarYSeguir(if (t.isEmpty()) "Lo dejo, señor." else Frases.cancelar(), seguir = true)
                    return@escuchar
                }
                ejecutarConfirmada(prep, tipo)
            }
        }
    }

    /** Dice la frase previa, hace la acción y JARVIS se retira en silencio. */
    private fun ejecutarConfirmada(prep: Acciones.Preparacion.Pregunta, tipo: String) {
        thread(name = "jarvis-confirmada") {
            // Llamada: avisa antes de marcar (después el audio es de la llamada).
            // WhatsApp (sin pregunta): primero deja el mensaje escrito y después dice «Todo listo».
            val despues = prep.pregunta == null
            if (!despues) try { Habla.decir(this, prep.antes) } catch (_: Exception) {}
            try { prep.hacer() } catch (e: Exception) {
                Registro.anotar(this, parte, "$tipo: ERROR ${e.javaClass.simpleName}: ${e.message}")
                handler.post { hablarYSeguir("Lo siento, señor, no pude hacerlo.", seguir = true) }
                return@thread
            }
            if (despues) { Thread.sleep(700); try { Habla.decir(this, prep.antes) } catch (_: Exception) {} }
            handler.post { Registro.anotar(this, parte, "Fin de la conversación tras $tipo"); terminarConversacion(null) }
        }
    }

    /**
     * Rutina al detener la alarma: Dave saluda con la hora, escucha la respuesta del señor
     * («buenos días, Jarvis», «ya estoy despierto»), le contesta, dice el clima y queda en
     * conversación. La alarma de respaldo (10 min) ya la dejó la alarma al detenerse.
     */
    private fun rutinaDespertar(respaldo: Boolean) {
        if (!activo) return
        if (atendiendo && !libre) { Registro.anotar(this, parte, "Rutina de despertar omitida: JARVIS ya estaba atendiendo"); return }
        soltarLibre()
        cerrarMicrofono()
        atendiendo = true
        avisarCambio()
        Registro.anotar(this, parte, "Rutina de despertar${if (respaldo) " (respaldo)" else ""}")
        Acciones.quitarModoNoche(this)
        Comentarios.yaSaludo(this)
        Cerebro.nuevaCharla()
        thread(name = "jarvis-despertar") {
            val c = java.util.Calendar.getInstance()
            val hora = Acciones.horaHablada(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
            val saludo = if (respaldo) "Señor, es su alarma de respaldo. Son ${hora}."
                else "${Frases.saludoDelMomento()} Son ${hora}."
            try { Habla.decir(this, saludo); Registro.anotar(this, parte, "Despertar: saludo dicho") } catch (e: Exception) {
                Registro.anotar(this, parte, "Despertar: ERROR al hablar: ${e.javaClass.simpleName}")
            }
            ultimaCharla = System.currentTimeMillis()
            handler.post {
                val o = oido
                if (o == null || !activo || !atendiendo) return@post
                o.escuchar { texto, error, ms ->
                    if (!activo || !atendiendo) return@escuchar
                    if (texto.isNullOrBlank()) Registro.anotar(this, parte, "Despertar: no oí respuesta (${Oido.describir(error ?: 0)}, $ms ms)")
                    else Registro.anotar(this, parte, "Despertar: respuesta de ${texto.trim().split(Regex("\\s+")).size} palabras en $ms ms")
                    thread(name = "jarvis-despertar-2") {
                        Frases.respuestaDespertar(texto)?.let { try { Habla.decir(this, it) } catch (_: Exception) {} }
                        if (!respaldo) {
                            val clima = try { Clima.hoy(this) } catch (e: Exception) {
                                Registro.anotar(this, parte, "Clima no disponible: ${e.javaClass.simpleName}"); null
                            }
                            if (clima != null) {
                                Registro.anotar(this, parte, "Clima dicho")
                                try { Habla.decir(this, clima) } catch (_: Exception) {}
                            }
                            else if (Clima.lugar(this) == null) Registro.anotar(this, parte, "Clima omitido: falta la ciudad en los ajustes")
                        }
                        handler.post { if (activo && atendiendo) escucharOrden(true) }
                    }
                }
            }
        }
    }

    // ── Manejo del celular: varias órdenes, rutinas, dictado y botón de asistente ──

    /** Órdenes que abren otra app o ponen sonido: JARVIS se retira para no escuchar ese audio como si fueran órdenes. */
    private fun seRetira(o: Orden) = o is Orden.MusicaTecla || o is Orden.MusicaBuscar || o is Orden.Tele || o is Orden.AbrirApp || o is Orden.Foto ||
        o is OrdenCelular.RedPerfil || o is OrdenCelular.RedBuscar || o is OrdenCelular.PublicarImagen || o is OrdenCelular.PublicarTexto ||
        o is OrdenCelular.Navegar || o is OrdenCelular.MapaBuscar || o is OrdenCelular.Atender || o is OrdenCelular.Video ||
        o is OrdenCelular.AbrirDocumento || (o is OrdenCelular.GrabarAudio && o.empezar)

    /** Hace las órdenes en fila y junta lo que haya que decir. */
    private fun hacerPrevias(l: List<Orden>): String {
        if (l.isEmpty()) return ""
        Registro.anotar(this, parte, "Varias órdenes en una frase: ${l.size + 1}")
        return l.map { o -> Acciones.ejecutar(this, o).also { Thread.sleep(250) } }.filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Corre una rutina por su hora o por el cargador. Si JARVIS está ocupado, espera. */
    private fun correrRutina(nombre: String, intentos: Int = 0) {
        val r = com.jarvis.asistente.rutinas.Rutinas.buscar(this, nombre) ?: return
        if (!activo) return
        if (atendiendo && !libre) { if (intentos < 15) handler.postDelayed({ correrRutina(nombre, intentos + 1) }, 20_000); return }
        val pausado = microfonoPausado
        soltarLibre()
        cerrarMicrofono()
        atendiendo = true
        hablaPropia = true
        avisarCambio()
        Registro.anotar(this, "Rutinas", "Corre sola (${r.cuando}): ${r.pasos.size} pasos")
        thread(name = "jarvis-rutina") {
            val dicho = Cadena.deRutina(r.pasos).map { o -> Acciones.ejecutar(this, o).also { Thread.sleep(250) } }.filter { it.isNotEmpty() }.distinct().joinToString(" ")
            handler.post { hablaPropia = false; if (activo) { if (pausado) { atendiendo = false; avisarCambio() } else terminarConversacion(dicho.ifEmpty { null }) } }
        }
    }

    /** Gestos siempre listos: cámara al desbloquear, apagada con la pantalla apagada. */
    private val pantallaGestos = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_USER_PRESENT -> com.jarvis.asistente.gestos.GestosService.autoIniciar(this@JarvisService)
                Intent.ACTION_SCREEN_OFF -> com.jarvis.asistente.gestos.GestosService.terminar(this@JarvisService)
            }
        }
    }

    private val alCargar = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            com.jarvis.asistente.rutinas.Rutinas.lista(this@JarvisService).filter { it.cuando == com.jarvis.asistente.rutinas.Cuando.CARGA }
                // Espera un poco para no pisar el comentario del cargador.
                .forEachIndexed { n, r -> handler.postDelayed({ correrRutina(r.nombre) }, 8_000L + n * 5_000L) }
        }
    }

    /** Botón de asistente del teléfono: como decir «Jarvis». */
    private fun atenderBoton() {
        if (!activo || (atendiendo && !libre)) return
        if (microfonoPausado) { microfonoPausado = false; refrescarNotificacion() }
        if (libre) { oido?.cancelar(); libre = false }
        handler.removeCallbacks(volverALibre)
        cerrarMicrofono()
        Registro.anotar(this, parte, "Llamado con el botón de asistente")
        atender()
    }

    private val anfitrion = object : Anfitrion {
        override val ctx: Context get() = this@JarvisService
        override val handler: Handler get() = this@JarvisService.handler
        override fun vivo() = activo && atendiendo && !microfonoPausado
        override fun escuchar(largo: Boolean, alTerminar: (String?) -> Unit) {
            val o = oido ?: return
            o.escuchar(dictado = largo) { texto, _, _ -> alTerminar(texto) }
        }
        override fun dejarDeEscuchar() { oido?.cancelar() }
        /** Por oraciones: un texto largo empieza a sonar antes y se corta si se apaga la escucha. */
        override fun decir(texto: String) {
            val partes = if (texto.length < 200) listOf(texto) else texto.split(Regex("(?<=[.!?…])\\s+|\n+")).filter { it.isNotBlank() }
            for (p in partes) { if (!vivo()) return; Habla.decir(this@JarvisService, p) }
        }
        override fun terminar(frase: String?) { ultimaCharla = System.currentTimeMillis(); if (activo && atendiendo) terminarConversacion(frase) }
    }

    /** Dictado o rutina nueva: conversaciones largas con sus propias reglas. Desde un hilo de trabajo. */
    private fun abrirModo(orden: Orden) {
        if (getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
            handler.post { hablarYSeguir("Señor, desbloquee el teléfono para eso, por favor.", seguir = true) }; return
        }
        when (orden) {
            is OrdenCelular.CrearRutina -> handler.post { ModoRutina(anfitrion, orden.nombre).empezar() }
            is OrdenCelular.Dictar -> {
                val rescatado = try { com.jarvis.asistente.documentos.Documentos.recuperar(this) } catch (e: Exception) {
                    // No se pudo guardar lo anterior: no se empieza otro, para no pisarlo.
                    Registro.anotar(this, "Dictado", "ERROR al recuperar el borrador: ${e.javaClass.simpleName}: ${e.message}")
                    handler.post { hablarYSeguir("Tengo un dictado anterior sin guardar y no puedo guardarlo, señor. Revise si queda espacio en el teléfono.", seguir = true) }; return
                }
                val saludo = (if (rescatado != null) "Guardé el dictado que había quedado a medias. " else "") + "¿Qué necesita escribir, señor?"
                handler.post { ModoDictado(anfitrion, null, orden.titulo).empezar(saludo) }
            }
            is OrdenCelular.SeguirDocumento -> {
                val D = com.jarvis.asistente.documentos.Documentos
                val d = try { D.recuperar(this); D.buscar(this, orden.nombre) } catch (_: Exception) { null }
                if (d == null) { handler.post { hablarYSeguir("No encuentro ese documento, señor. Puedo empezar uno nuevo.", seguir = true) }; return }
                // Si lo tocó en Word, JARVIS no conoce esos cambios: no lo pisa, sigue en una hoja nueva.
                val tocado = D.cambiado(this, d)
                val saludo = if (tocado) "Ese documento cambió en Word, señor. Para no pisarlo, seguimos en uno nuevo. Lo escucho."
                    else "Seguimos con ${d.nombre}, señor. Terminaba en: ${d.parrafos.lastOrNull()?.texto?.split(" ")?.takeLast(8)?.joinToString(" ") ?: "nada"}. Lo escucho."
                handler.post { (if (tocado) ModoDictado(anfitrion, null, "${d.nombre}, continuación") else ModoDictado(anfitrion, d, null)).empezar(saludo) }
            }
            else -> handler.post { escucharOrden(true) }
        }
    }

    /** Un recordatorio llegó a su hora: si JARVIS está libre, lo dice en voz alta. */
    private fun recordar(texto: String) {
        if (texto.isBlank()) return
        if (atendiendo && !libre) { handler.postDelayed({ recordar(texto) }, 20_000); return }
        // En la escucha continua `atendiendo` queda siempre en true: se corta la escucha libre para hablar.
        soltarLibre()
        cerrarMicrofono()
        atendiendo = true
        hablaPropia = true
        thread(name = "jarvis-recordar") {
            try { Habla.decir(this, "Señor, le recuerdo: $texto") } catch (_: Exception) {}
            handler.post { hablaPropia = false; terminarConversacion(null) }
        }
    }

    /** Escucha continua: si estaba escuchando libre, corta el reconocedor para que JARVIS pueda hablar solo. */
    private fun soltarLibre() {
        if (!libre) return
        oido?.cancelar()
        libre = false
    }

    /** Se conectó o desconectó un auricular Bluetooth con micrófono. */
    private fun alCambiarAuricular(conectado: Boolean) {
        val modo = com.jarvis.asistente.voz.Auricular.modo(this)
        Registro.anotar(this, parte, "Auricular Bluetooth ${if (conectado) "conectado" else "desconectado"} (modo: ${modo.titulo})")
        if (!activo || atendiendo || microfonoPausado) return
        if (modo == com.jarvis.asistente.voz.Auricular.Modo.SIEMPRE) {
            // Se reabre el micrófono para pasar al del auricular (o volver al del teléfono).
            cerrarMicrofono()
            if (conectado) {
                atendiendo = true
                thread(name = "jarvis-auricular") {
                    if (com.jarvis.asistente.voz.Auricular.abrir(this)) try { Habla.decir(this, "Auriculares conectados, señor. Lo escucho por aquí.") } catch (_: Exception) {}
                    handler.post { atendiendo = false; if (activo && !microfonoPausado) abrirMicrofono() }
                }
            } else abrirMicrofono()
        }
    }

    /** Comentario propio (personalidad): habla solo si JARVIS está libre y vuelve a esperar «Jarvis». */
    private fun comentar(frases: List<String>) {
        if (!activo || (atendiendo && !libre) || microfonoPausado || frases.isEmpty()) return
        soltarLibre()
        cerrarMicrofono()
        atendiendo = true
        hablaPropia = true
        avisarCambio()
        thread(name = "jarvis-comentario") {
            for (f in frases) try { Habla.decir(this, f) } catch (_: Exception) {}
            ultimaCharla = System.currentTimeMillis()
            handler.post { hablaPropia = false; terminarConversacion(null) }
        }
    }

    /** Dice [frase] y, si [seguir], vuelve a escuchar en modo conversación. */
    private fun hablarYSeguir(frase: String, seguir: Boolean) {
        thread(name = "jarvis-habla") {
            val inicio = System.currentTimeMillis()
            val voz = try { Habla.decir(this, frase) } catch (e: Exception) { "error: ${e.message}" }
            Registro.anotar(this, parte, "Respondió con voz $voz en ${System.currentTimeMillis() - inicio} ms (${Habla.salida}, volumen ${Habla.volumen(this)})")
            handler.post { if (seguir && activo && atendiendo) escucharOrden(true) }
        }
    }

    /**
     * Dice la despedida (si hay) y vuelve a esperar «Jarvis»; con la escucha continua, en cambio, sigue
     * escuchando libre (sin «Jarvis»). Con [esperarAudio] (música/video sonando) espera «Jarvis» hasta que el audio pare.
     */
    private fun terminarConversacion(frase: String?, esperarAudio: Boolean = false) {
        dudosa = false
        thread(name = "jarvis-fin") {
            if (frase != null) {
                val inicio = System.currentTimeMillis()
                val voz = try { Habla.decir(this, frase) } catch (e: Exception) { "error: ${e.message}" }
                Registro.anotar(this, parte, "Respondió con voz $voz en ${System.currentTimeMillis() - inicio} ms (${Habla.salida}, volumen ${Habla.volumen(this)})")
            }
            // Modo «solo al hablar»: se suelta el canal del auricular para que la música vuelva a sonar bien.
            if (!com.jarvis.asistente.voz.Auricular.corresponde(this, enConversacion = false)) com.jarvis.asistente.voz.Auricular.soltar(this)
            handler.post {
                if (activo && !microfonoPausado && sesionAbierta && continuaAhora() && !esperarAudio) {
                    if (musicaSonando()) {
                        // Música, tele o un video recién puestos: «Jarvis» hasta que paren; después sigue libre sola.
                        Registro.anotar(this, parte, "Escucha continua en pausa mientras suena audio")
                    } else {
                        if (!libre) Registro.anotar(this, parte, "Escucha continua: sigo atento sin «Jarvis»")
                        libre = true
                        atendiendo = true
                        escucharOrden(true, Long.MAX_VALUE)
                        return@post
                    }
                }
                libre = false
                atendiendo = false
                enConversacion = false
                if (activo && !microfonoPausado) abrirMicrofono()
                if (sesionAbierta && continuaAhora()) { handler.removeCallbacks(volverALibre); handler.postDelayed(volverALibre, 10_000) }
                avisarCambio()
            }
        }
    }

    /** También cuenta grabar audio o video: abrir el reconocedor le sacaría el micrófono a la grabación. */
    private fun musicaSonando() = com.jarvis.asistente.grabar.Grabadora.activa || com.jarvis.asistente.grabar.VideoActivity.activa ||
        try { getSystemService(AudioManager::class.java).isMusicActive } catch (_: Exception) { false }

    /** Cada 10 s, mientras espera «Jarvis» por audio sonando: si ya paró, vuelve a escuchar libre. */
    private val volverALibre = object : Runnable {
        override fun run() {
            if (!activo || !sesionAbierta || !continuaAhora()) return
            if (atendiendo || microfonoPausado) return
            if (musicaSonando()) { handler.postDelayed(this, 10_000); return }
            cerrarMicrofono()
            Registro.anotar(this@JarvisService, parte, "Escucha continua: el audio paró, sigo atento sin «Jarvis»")
            libre = true
            atendiendo = true
            avisarCambio()
            escucharOrden(true, Long.MAX_VALUE)
        }
    }

    private fun pantalla(): String =
        if (getSystemService(android.os.PowerManager::class.java).isInteractive) "encendida" else "apagada"

    private fun cerrarMicrofono() {
        leyendo = false
        hilo?.join(1000)
        hilo = null
    }

    private fun pausar() {
        if (!activo || microfonoPausado) return
        oido?.cancelar(); atendiendo = false; enConversacion = false; libre = false
        handler.removeCallbacks(volverALibre)
        cerrarMicrofono()
        thread { com.jarvis.asistente.voz.Auricular.soltar(this) }
        microfonoPausado = true
        Registro.anotar(this, parte, "Micrófono en pausa")
        refrescarNotificacion(); avisarCambio()
    }

    private fun reanudar() {
        if (!activo || !microfonoPausado) return
        microfonoPausado = false
        if (!atendiendo) { if (sesionAbierta && continuaAhora()) handler.post(volverALibre) else abrirMicrofono() }
        Registro.anotar(this, parte, "Micrófono reanudado")
        refrescarNotificacion(); avisarCambio()
    }

    private fun apagar(motivo: String) {
        Registro.anotar(this, parte, "APAGADA ($motivo). ${bateria()}")
        Vigia.apagadaAPedido(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Cada minuto: libera Gemma si hace 5 minutos que no se usa. */
    private val revisarCerebro = object : Runnable {
        override fun run() {
            if (!atendiendo) Cerebro.liberarSiOcioso(this@JarvisService)
            handler.postDelayed(this, 60_000)
        }
    }

    private val latido = object : Runnable {
        override fun run() {
            val nuevos = bloques - bloquesEnLatido
            bloquesEnLatido = bloques
            // Una hora de audio continuo son 45 000 bloques de 80 ms.
            Registro.anotar(this@JarvisService, parte,
                "Sigue encendida. ${bateria()} | audio en la última hora: $nuevos bloques (~45000 si no hubo pausas) | " +
                    "detecciones en total: $detecciones")
            handler.postDelayed(this, LATIDO_MS)
        }
    }

    private fun bateria(): String {
        val bm = getSystemService(BatteryManager::class.java)
        val nivel = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return "Batería $nivel%${if (bm.isCharging) " (cargando)" else ""}"
    }

    private fun crearCanal() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "JARVIS escuchando", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Aviso fijo mientras JARVIS tiene el micrófono abierto"
            })
    }

    private fun accion(titulo: String, accion: String, codigo: Int) = Notification.Action.Builder(null, titulo,
        PendingIntent.getService(this, codigo, Intent(this, JarvisService::class.java).setAction(accion),
            PendingIntent.FLAG_IMMUTABLE)).build()

    private fun notificacion(): Notification {
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(abrir)
            .setOngoing(true)
        if (microfonoPausado) {
            b.setContentTitle("JARVIS en pausa")
                .setContentText("El micrófono está cerrado.")
                .addAction(accion("Reanudar", ACCION_REANUDAR, 2))
        } else {
            b.setContentTitle("JARVIS escuchando")
                .setContentText("Decí «Jarvis». El audio se analiza en el teléfono y no se guarda.")
                .addAction(accion("Pausar micrófono", ACCION_PAUSAR, 1))
        }
        return b.addAction(accion("Apagar", ACCION_APAGAR, 3)).build()
    }

    private fun refrescarNotificacion() =
        getSystemService(NotificationManager::class.java).notify(NOTIF, notificacion())

    private fun avisarCambio() {
        TileService.requestListeningState(this, ComponentName(this, JarvisTile::class.java))
        alCambiar?.invoke()
    }

    override fun onDestroy() {
        if (activo && Vigia.debeEscuchar(this)) Registro.anotar(this, parte, "Se cerró sin que la apagaran (lo cerró el sistema)")
        comentarios?.detener(); comentarios = null
        try { unregisterReceiver(alCargar) } catch (_: Exception) {}
        try { unregisterReceiver(pantallaGestos) } catch (_: Exception) {}
        ModoDictado.actual?.abandonar()
        com.jarvis.asistente.grabar.Grabadora.terminar(this)
        com.jarvis.asistente.voz.Auricular.dejarDeVigilar(this, vigiaAuricular); vigiaAuricular = null
        com.jarvis.asistente.voz.Auricular.soltar(this)
        handler.removeCallbacksAndMessages(null)
        oido?.cancelar(); oido = null
        cerrarMicrofono()
        pitido?.release(); pitido = null
        Habla.liberar()
        thread(name = "jarvis-voz-fin") { VozDueno.liberar() }
        detectorLibre?.let { d -> thread { Thread.sleep(500); synchronized(d) { d.close() } } }; detectorLibre = null
        handler.removeCallbacks(revisarCerebro)
        thread(name = "jarvis-cerebro-fin") { Cerebro.liberar() }
        activo = false
        microfonoPausado = false
        atendiendo = false
        avisarCambio()
        super.onDestroy()
    }

    companion object {
        const val CANAL = "escucha"
        const val NOTIF = 1
        const val ACCION_APAGAR = "com.jarvis.asistente.APAGAR"
        const val ACCION_PAUSAR = "com.jarvis.asistente.PAUSAR"
        const val ACCION_REANUDAR = "com.jarvis.asistente.REANUDAR"
        const val EXTRA_ORIGEN = "origen"
        const val LATIDO_MS = 60 * 60_000L
        /** Bloques de 80 ms que se graban después de detectar «Jarvis», para reconocer la voz con la palabra entera. */
        const val BLOQUES_COLA = 2
        /** Bloques de 80 ms en silencio total: 5 s para anotarlo, 30 s para reabrir el micrófono. */
        const val MUDOS_AVISO = 62
        const val MUDOS_REABRIR = 375
        const val MAX_FALLOS_LIBRE = 4
        /** Una orden muy corta vale si la voz del señor se reconoció hace menos que esto. */
        const val VOZ_SEGURA_MS = 30_000L

        @Volatile var activo = false; private set
        @Volatile var microfonoPausado = false; private set
        @Volatile var bloques = 0L; private set
        @Volatile var atendiendo = false; private set
        @Volatile var enConversacion = false; private set
        /** Ventanas seguidas del reconocedor sin que se hable antes de cerrar la conversación (~5 s cada una). */
        const val SILENCIO_FIN_MS = 15_000L
        @Volatile var detecciones = 0; private set
        @Volatile var frasesEntendidas = 0; private set
        @Volatile var fallos = 0; private set
        /** Última orden entendida: solo en memoria, para mostrarla en pantalla. */
        @Volatile var ultimaFrase: String? = null; private set
        /** Tipo de la última acción (hora, alarma…), para mostrarlo en pantalla. */
        @Volatile var ultimaAccion: String? = null; private set
        /** La pantalla principal se suscribe para refrescar el estado. */
        var alCambiar: (() -> Unit)? = null

        fun continua(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE).getBoolean("escucha_continua", true)
        fun setContinua(ctx: Context, si: Boolean) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE).edit().putBoolean("escucha_continua", si).apply()
        fun encender(ctx: Context) = ctx.startForegroundService(Intent(ctx, JarvisService::class.java))
        const val ACCION_DESPERTAR = "com.jarvis.asistente.DESPERTAR"
        const val ACCION_RECORDAR = "com.jarvis.asistente.RECORDAR"
        const val EXTRA_RESPALDO = "respaldo"
        const val ACCION_ATENDER = "com.jarvis.asistente.ATENDER"
        const val ACCION_RUTINA = "com.jarvis.asistente.CORRER_RUTINA"

        /** Botón de asistente: enciende la escucha si hace falta y atiende. */
        fun atenderAhora(ctx: Context) = try {
            ctx.startForegroundService(Intent(ctx, JarvisService::class.java).setAction(ACCION_ATENDER))
        } catch (e: Exception) { Registro.anotar(ctx, "Asistente", "No se pudo arrancar la escucha: ${e.javaClass.simpleName}"); null }

        /** Rutina con hora: la hace JARVIS si está encendido; si no, deja un aviso. */
        fun hacerRutina(ctx: Context, nombre: String) {
            if (activo) try { ctx.startService(Intent(ctx, JarvisService::class.java).setAction(ACCION_RUTINA).putExtra(EXTRA_TEXTO, nombre)); return } catch (_: Exception) {}
            Registro.anotar(ctx, "Rutinas", "No corrió: JARVIS estaba apagado")
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("rutinas", "Rutinas", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(910, Notification.Builder(ctx, "rutinas").setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("No pude hacer la rutina «$nombre»").setContentText("JARVIS estaba apagado. Enciéndalo para que funcione sola.")
                .setContentIntent(PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).setAutoCancel(true).build())
        }
        const val EXTRA_TEXTO = "texto"

        /** Desde la pantalla de alarma (visible): enciende la escucha si hace falta y corre la rutina. */
        fun despertar(ctx: Context, respaldo: Boolean) = try {
            ctx.startForegroundService(Intent(ctx, JarvisService::class.java).setAction(ACCION_DESPERTAR).putExtra(EXTRA_RESPALDO, respaldo))
        } catch (e: Exception) { Registro.anotar(ctx, "Despertador", "No se pudo arrancar a JARVIS: ${e.javaClass.simpleName}"); null }

        const val ACCION_DECIR = "com.jarvis.asistente.DECIR"
        /** Aviso corto en voz alta, solo si la escucha está encendida y libre. */
        fun decir(ctx: Context, texto: String) = try {
            if (activo) ctx.startService(Intent(ctx, JarvisService::class.java).setAction(ACCION_DECIR).putExtra(EXTRA_TEXTO, texto)) else null
        } catch (_: Exception) { null }

        fun decirRecordatorio(ctx: Context, texto: String) = try {
            ctx.startService(Intent(ctx, JarvisService::class.java).setAction(ACCION_RECORDAR).putExtra(EXTRA_TEXTO, texto))
        } catch (_: Exception) { null }

        fun apagar(ctx: Context, origen: String) = ctx.startService(
            Intent(ctx, JarvisService::class.java).setAction(ACCION_APAGAR).putExtra(EXTRA_ORIGEN, origen))
    }
}
