package com.jarvis.asistente.servicio

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.util.Registro

/** Botón de JARVIS en los ajustes rápidos: enciende o apaga la escucha sin abrir la app. */
class JarvisTile : TileService() {
    override fun onStartListening() = refrescar()

    override fun onClick() {
        if (JarvisService.activo) {
            Registro.anotar(this, "Ajustes rápidos", "Apagar escucha")
            JarvisService.apagar(this, "desde ajustes rápidos")
            qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
            return
        }
        // Sin permiso de micrófono se abre la app para pedirlo.
        val destino = if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            ActivarActivity::class.java else MainActivity::class.java
        val intent = Intent(this, destino).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
    }

    private fun refrescar() {
        val t = qsTile ?: return
        t.state = if (JarvisService.activo) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.subtitle = when {
            !JarvisService.activo -> "Apagado"
            JarvisService.microfonoPausado -> "En pausa"
            else -> "Escuchando"
        }
        t.updateTile()
    }
}
