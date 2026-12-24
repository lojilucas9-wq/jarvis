package com.jarvis.asistente.musica

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent

/**
 * Control de la música que esté sonando (Spotify, YouTube Music, YouTube…) con las teclas
 * multimedia del sistema, y búsqueda de canciones en la app de música.
 */
object Musica {
    const val SPOTIFY = "com.spotify.music"
    const val YT_MUSIC = "com.google.android.apps.youtube.music"
    const val YOUTUBE = "com.google.android.youtube"

    enum class Tecla(val codigo: Int) {
        SIGUIENTE(KeyEvent.KEYCODE_MEDIA_NEXT), ANTERIOR(KeyEvent.KEYCODE_MEDIA_PREVIOUS),
        PAUSA(KeyEvent.KEYCODE_MEDIA_PAUSE), SEGUIR(KeyEvent.KEYCODE_MEDIA_PLAY),
    }

    fun tecla(ctx: Context, t: Tecla) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val ahora = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(ahora, ahora, KeyEvent.ACTION_DOWN, t.codigo, 0))
        am.dispatchMediaKeyEvent(KeyEvent(ahora, ahora + 20, KeyEvent.ACTION_UP, t.codigo, 0))
    }

    /** Abre la app de música (Spotify, si no YouTube Music) y, cuando cargó, le da play a lo último que sonaba. */
    fun abrirYReproducir(ctx: Context) {
        val p = listOf(SPOTIFY, YT_MUSIC).firstOrNull { instalada(ctx, it) } ?: return
        val i = ctx.packageManager.getLaunchIntentForPackage(p) ?: return
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(3500)
        if (!sonando(ctx)) tecla(ctx, Tecla.SEGUIR)
    }

    fun sonando(ctx: Context) = ctx.getSystemService(AudioManager::class.java).isMusicActive

    fun instalada(ctx: Context, paquete: String) =
        try { ctx.packageManager.getPackageInfo(paquete, 0); true } catch (_: Exception) { false }

    /** App pedida por nombre («en spotify», «en youtube») → paquete. */
    fun paqueteDe(app: String?): String? {
        val a = app?.lowercase()?.replace(" ", "") ?: return null
        return when {
            "spotify" in a -> SPOTIFY
            "music" in a -> YT_MUSIC
            "youtube" in a || "yutub" in a -> YOUTUBE
            else -> null
        }
    }

    /**
     * Busca y reproduce [busqueda]. Spotify y YouTube Music aceptan «reproducir desde búsqueda»
     * (empiezan solos con el mejor resultado); YouTube solo muestra los resultados.
     * Devuelve el paquete usado, o null si no hay ninguna app que pueda.
     */
    fun buscar(ctx: Context, busqueda: String, app: String?): String? {
        val pedida = paqueteDe(app)
        val candidatas = (listOfNotNull(pedida) + listOf(SPOTIFY, YT_MUSIC, YOUTUBE)).distinct()
            .filter { instalada(ctx, it) }
            .let { if (pedida != null && pedida in it) listOf(pedida) else it }
        for (p in candidatas) {
            val i = if (p == YOUTUBE) Intent(Intent.ACTION_SEARCH).setPackage(p).putExtra("query", busqueda)
            else Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(p)
                .putExtra(SearchManager.QUERY, busqueda)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(ctx.packageManager) == null) continue
            ctx.startActivity(i)
            return p
        }
        return null
    }
}
