package com.jarvis.asistente.voz

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import com.jarvis.asistente.util.Registro

/**
 * Auriculares Bluetooth: JARVIS escucha por el micrófono del auricular y contesta por ahí.
 * Usa el canal de «llamada» del Bluetooth (SCO), que es el único que trae el micrófono del auricular.
 * Mientras ese canal está abierto, la música suena con calidad de llamada; por eso hay dos modos:
 *  - CONVERSACION (recomendado): «Jarvis» se oye con el micrófono del teléfono; al detectarlo, la charla
 *    sigue por el auricular y al terminar se suelta el canal (la música vuelve a sonar bien).
 *  - SIEMPRE: también «Jarvis» se escucha por el auricular, mientras esté conectado.
 */
object Auricular {
    enum class Modo(val titulo: String) { APAGADO("Apagado"), CONVERSACION("Solo al hablar con JARVIS"), SIEMPRE("Siempre por el auricular") }

    private const val PARTE = "Auricular"
    @Volatile var abierto = false; private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
    fun modo(ctx: Context): Modo = try { Modo.valueOf(prefs(ctx).getString("auricular", Modo.CONVERSACION.name)!!) } catch (_: Exception) { Modo.CONVERSACION }
    fun setModo(ctx: Context, m: Modo) = prefs(ctx).edit().putString("auricular", m.name).apply()

    private fun am(ctx: Context) = ctx.getSystemService(AudioManager::class.java)

    /** Tipos de auricular Bluetooth con micrófono: clásico (SCO) y LE Audio (auriculares nuevos). */
    private val TIPOS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
    private fun esAuricular(d: AudioDeviceInfo?) = d != null && d.type in TIPOS

    /** El auricular Bluetooth con micrófono, si hay uno conectado. */
    fun dispositivo(ctx: Context): AudioDeviceInfo? =
        am(ctx).availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
            ?: am(ctx).availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }

    fun conectado(ctx: Context) = dispositivo(ctx) != null

    /** Micrófono del auricular (para el detector de «Jarvis» en modo SIEMPRE). */
    fun entrada(ctx: Context): AudioDeviceInfo? =
        am(ctx).getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { esAuricular(it) }

    /** ¿Hay que usar el auricular ahora? [enConversacion]: JARVIS está atendiendo una orden. */
    fun corresponde(ctx: Context, enConversacion: Boolean): Boolean = when (modo(ctx)) {
        Modo.APAGADO -> false
        Modo.CONVERSACION -> enConversacion && conectado(ctx)
        Modo.SIEMPRE -> conectado(ctx)
    }

    /** Abre el canal del auricular (micrófono + voz). Espera hasta 2 s a que se conecte. Llamar fuera del hilo principal. */
    fun abrir(ctx: Context): Boolean {
        if (abierto && esAuricular(am(ctx).communicationDevice)) return true
        val d = dispositivo(ctx) ?: run { Registro.anotar(ctx, PARTE, "No hay auricular con micrófono disponible"); return false }
        // Muchos teléfonos (Xiaomi incluido) solo abren el micrófono del auricular en «modo llamada».
        try { am(ctx).mode = AudioManager.MODE_IN_COMMUNICATION } catch (_: Exception) {}
        val ok = try { am(ctx).setCommunicationDevice(d) } catch (e: Exception) {
            Registro.anotar(ctx, PARTE, "ERROR al abrir: ${e.javaClass.simpleName}: ${e.message}"); false
        }
        if (!ok) { try { am(ctx).mode = AudioManager.MODE_NORMAL } catch (_: Exception) {}; Registro.anotar(ctx, PARTE, "El sistema no dejó usar el auricular"); return false }
        val limite = System.currentTimeMillis() + 2000
        while (System.currentTimeMillis() < limite && !esAuricular(am(ctx).communicationDevice)) Thread.sleep(50)
        val conectado = esAuricular(am(ctx).communicationDevice)
        // El canal tarda un poco más en tener sonido aunque ya figure conectado.
        Thread.sleep(300)
        abierto = true
        Registro.anotar(ctx, PARTE, "Canal del auricular abierto (${if (d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) "LE Audio" else "SCO"}${if (conectado) "" else ", el sistema aún no lo confirmó"})")
        return true
    }

    fun soltar(ctx: Context) {
        if (!abierto) return
        abierto = false
        try { am(ctx).clearCommunicationDevice() } catch (_: Exception) {}
        try { am(ctx).mode = AudioManager.MODE_NORMAL } catch (_: Exception) {}
        Registro.anotar(ctx, PARTE, "Canal del auricular cerrado")
    }

    /** Avisa cuando se conecta o desconecta un auricular con micrófono. */
    fun vigilar(ctx: Context, handler: Handler, alCambiar: (conectado: Boolean) -> Unit): AudioDeviceCallback {
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                if (added.any { esAuricular(it) }) alCambiar(true)
            }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                if (removed.any { esAuricular(it) }) { abierto = false; alCambiar(false) }
            }
        }
        am(ctx).registerAudioDeviceCallback(cb, handler)
        return cb
    }

    fun dejarDeVigilar(ctx: Context, cb: AudioDeviceCallback?) { if (cb != null) try { am(ctx).unregisterAudioDeviceCallback(cb) } catch (_: Exception) {} }
}
