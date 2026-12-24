package com.jarvis.asistente.gestos

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * La «cosa» agarrada flotando sobre la pantalla: una tarjeta con la imagen de lo que se agarró que sigue a
 * la mano mientras el puño está cerrado, y que sale volando hacia arriba (hacia la computadora) al soltar.
 * Necesita el permiso «mostrar sobre otras apps», que JARVIS ya pide para abrir apps; sin él no se dibuja nada.
 */
class Arrastre(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var vista: View? = null
    private var etiqueta: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private val ancho = (ctx.resources.displayMetrics.widthPixels * 0.42f).toInt()

    fun mostrar(jpeg: ByteArray?, texto: String) = main.post {
        if (!Settings.canDrawOverlays(ctx)) return@post
        quitarYa()
        val d = ctx.resources.displayMetrics.density
        val caja = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply { setColor(Color.parseColor("#E60B1A33")); cornerRadius = 14 * d; setStroke((2 * d).toInt(), Color.parseColor("#E9B949")) }
            elevation = 18 * d
        }
        if (jpeg != null) BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.let { b ->
            caja.addView(ImageView(ctx).apply { setImageBitmap(b); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER },
                LinearLayout.LayoutParams(ancho, (ancho * b.height / b.width.toFloat()).toInt().coerceAtMost((ancho * 1.6f).toInt())))
        }
        etiqueta = TextView(ctx).apply { setTextColor(Color.parseColor("#F5D27A")); textSize = 12f; maxLines = 2; this.text = texto; setPadding(0, (4 * d).toInt(), 0, 0) }
        caja.addView(etiqueta, LinearLayout.LayoutParams(ancho, LinearLayout.LayoutParams.WRAP_CONTENT))
        val p = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 0 }
        try {
            wm.addView(caja, p); vista = caja; params = p
            caja.scaleX = 2.2f; caja.scaleY = 2.2f; caja.alpha = 0.3f
            caja.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260).start()
        } catch (_: Exception) {}
    }

    fun texto(t: String) = main.post { etiqueta?.text = t }

    /** Llegó la imagen de la pantalla después de mostrar la tarjeta: se rehace con la imagen y el mismo texto. */
    fun imagen(jpeg: ByteArray) = main.post {
        val v = vista ?: return@post
        val t = etiqueta?.text?.toString() ?: ""
        val p = params
        mostrar(jpeg, t)
        main.post { val q = params; if (p != null && q != null) { q.x = p.x; q.y = p.y; try { wm.updateViewLayout(vista, q) } catch (_: Exception) {} } }
    }

    /** [x], [y] normalizados (0–1) de la palma, ya como se ve en la pantalla. */
    fun mover(x: Float, y: Float) = main.post {
        val v = vista ?: return@post; val p = params ?: return@post
        val m = ctx.resources.displayMetrics
        val nx = (x * m.widthPixels - v.width / 2f).toInt().coerceIn(0, maxOf(0, m.widthPixels - v.width))
        val ny = (y * m.heightPixels - v.height / 2f).toInt().coerceIn(0, maxOf(0, m.heightPixels - v.height))
        // Suavizado: se acerca de a poco para que no tiemble.
        p.x = (p.x * 0.5f + nx * 0.5f).toInt(); p.y = (p.y * 0.5f + ny * 0.5f).toInt()
        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
    }

    /** Al soltar: la tarjeta se achica y sale volando hacia arriba. */
    fun lanzar() = main.post {
        val v = vista ?: return@post
        v.animate().translationY(-ctx.resources.displayMetrics.heightPixels.toFloat()).scaleX(0.3f).scaleY(0.3f).alpha(0f)
            .setDuration(420).withEndAction { quitarYa() }.start()
    }

    fun quitar() = main.post {
        val v = vista ?: return@post
        v.animate().alpha(0f).setDuration(200).withEndAction { quitarYa() }.start()
    }

    private fun quitarYa() {
        vista?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        vista = null; params = null; etiqueta = null
    }
}
