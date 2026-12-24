package com.jarvis.asistente.gestos

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast

/** Pide el permiso de Android para capturar la pantalla (un aviso por vez) y enciende los gestos. */
class GestosActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Falta el permiso de cámara (JARVIS › Ajustes › Permisos).", Toast.LENGTH_LONG).show()
            finish(); return
        }
        // Gestos siempre listos: se abre un instante (invisible) solo para que Android deje usar la cámara
        // en segundo plano, y sin pedir captura de pantalla (la imagen de respaldo la da el asistente).
        if (intent.getBooleanExtra(GestosService.EXTRA_AUTO, false)) {
            try { startForegroundService(Intent(this, GestosService::class.java).putExtra(GestosService.EXTRA_AUTO, true)) } catch (_: Exception) {}
            finish(); overridePendingTransition(0, 0); return
        }
        @Suppress("DEPRECATION")
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, GestosService::class.java)
                .putExtra(GestosService.EXTRA_CODIGO, resultCode).putExtra(GestosService.EXTRA_DATOS, data))
            Toast.makeText(this, "Gestos activos: palma abierta → puño para agarrar; abra la mano para soltar en la PC.", Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
