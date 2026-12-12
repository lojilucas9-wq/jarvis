package com.jarvis.pruebas.pruebas

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import com.jarvis.pruebas.util.Pantalla
import com.jarvis.pruebas.util.Registro

class Prueba1Activity : Activity() {
    private val id = "P1"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dibujar()
    }

    override fun onResume() {
        super.onResume()
        dibujar()
    }

    private fun dibujar() {
        val p = Pantalla(this, "Prueba 1 · Escucha con pantalla apagada")
        p.texto("Qué hace: mantiene el detector de «Hey Jarvis» activo con una notificación fija, " +
            "y cada 10 minutos anota si sigue vivo, la batería y cuánto audio ha analizado. " +
            "El audio no se guarda ni se envía. Verás el icono de micrófono activo de Android todo el rato.")

        val pm = getSystemService(PowerManager::class.java)
        val sinOptimizar = pm.isIgnoringBatteryOptimizations(packageName)
        p.texto("Antes de empezar, configura estos 4 ajustes (solo afectan a esta app):", negrita = true)
        p.boton("1. Inicio automático (Xiaomi)") { abrirAutostart() }
        p.boton("2. Ahorro de batería de la app → «Sin restricciones»") { abrirDetalles() }
        p.boton("3. Optimización de batería de Android: ${if (sinOptimizar) "YA desactivada ✓" else "pendiente"}") {
            try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) { abrirDetalles() }
        }
        p.texto("4. Abre Recientes, mantén pulsada esta app y toca el candado.")

        p.texto("La prueba:", negrita = true)
        p.boton("Empezar escucha") { empezar() }
        p.texto("Después apaga la pantalla y deja el teléfono DESENCHUFADO al menos 2 horas (mejor toda la noche " +
            "si quieres probar la supervivencia; en ese caso enchufado está bien, pero entonces la batería no se mide). " +
            "Puedes decir «Hey Jarvis» de vez en cuando: debería sonar un pitido.")
        p.boton("Detener escucha") { EscuchaService.detener(this); dibujar() }

        p.texto("Resumen:", negrita = true)
        p.texto(resumen(), tam = 14f)
        p.texto("Registro de esta prueba:", negrita = true)
        p.texto(Registro.leer(this, id).ifEmpty { "Nada todavía." }, tam = 12f)
    }

    private fun empezar() {
        val faltan = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (faltan.isNotEmpty()) { requestPermissions(faltan.toTypedArray(), 1); return }
        val pm = getSystemService(PowerManager::class.java)
        Registro.anotar(this, id, "Ajustes: optimización Android desactivada=${pm.isIgnoringBatteryOptimizations(packageName)}")
        EscuchaService.iniciar(this)
        dibujar()
    }

    /** Calcula duración, huecos y consumo a partir de las líneas del registro. */
    private fun resumen(): String {
        val lineas = Registro.leer(this, id).lines().filter { it.isNotBlank() }
        val ini = lineas.indexOfLast { it.contains("INICIO.") }
        if (ini < 0) return "Sin sesiones todavía."
        val sesion = lineas.drop(ini)
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fun hora(l: String) = fmt.parse(l.substring(0, 19))!!.time
        fun bat(l: String) = Regex("batería (\\d+)%").find(l)?.groupValues?.get(1)?.toInt()
        val latidos = sesion.filter { it.contains("VIVO.") }
        val t0 = hora(sesion.first())
        val tUlt = hora(sesion.last())
        val horas = (tUlt - t0) / 3_600_000.0
        var huecoMax = 0L
        var prev = t0
        for (l in latidos) { val t = hora(l); huecoMax = maxOf(huecoMax, t - prev); prev = t }
        val b0 = bat(sesion.first())
        val bUlt = latidos.lastOrNull()?.let { bat(it) } ?: b0
        val consumo = if (b0 != null && bUlt != null && horas > 0.2) "%.1f %% por hora".format((b0 - bUlt) / horas) else "aún sin datos"
        val cargo = sesion.any { it.contains("(cargando)") }
        return "Duración registrada: ${"%.1f".format(horas)} h\n" +
            "Latidos: ${latidos.size} (uno cada 10 min si todo va bien)\n" +
            "Mayor hueco entre latidos: ${huecoMax / 60000} min (si es mucho más de 10, HyperOS pausó o cerró la app)\n" +
            "Consumo: $consumo${if (cargo) " (estuvo cargando en algún momento: el consumo no es fiable)" else ""}\n" +
            "Detecciones: ${sesion.count { it.contains("Detección") }}"
    }

    private fun abrirAutostart() {
        val intentos = listOf(
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
        )
        for (i in intentos) {
            try { startActivity(i); return } catch (_: Exception) {}
        }
        abrirDetalles()
    }

    private fun abrirDetalles() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
}
