package com.jarvis.asistente.gestos

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.service.voice.VoiceInteractionSession
import com.jarvis.asistente.pantalla.JarvisVoiceService
import com.jarvis.asistente.util.Registro

/**
 * Lo que la mano «agarra»: la cosa real que está abierta en la pantalla, cuando la app la comparte con el
 * asistente del teléfono (AssistContent). Si no la comparte, queda la captura de pantalla como respaldo.
 */
sealed class Agarre(val descripcion: String) {
    class Enlace(val url: String, val titulo: String?) : Agarre("Página: ${titulo ?: url}")
    class Archivo(val uri: Uri, val nombre: String) : Agarre("Archivo: $nombre")
    class Texto(val texto: String) : Agarre("Texto (${texto.length} letras)")
    class Captura(val jpeg: ByteArray) : Agarre("Captura de pantalla")

    companion object {
        @Volatile private var esperando: ((Agarre?) -> Unit)? = null
        /** Imagen de la pantalla que da el asistente (respaldo cuando no hay captura propia ni contenido real). */
        @Volatile var alCapturar: ((ByteArray) -> Unit)? = null

        // ---- Preparado con el botón de Inicio (lo único que HyperOS deja ver: cuando el usuario abre el asistente)
        @Volatile private var preparado: Agarre? = null
        @Volatile private var preparadoImagen: ByteArray? = null
        @Volatile private var preparadoEn = 0L

        /** Lo llama la sesión del asistente abierta por el usuario mientras los gestos están listos. */
        fun preparar(ctx: Context, estado: VoiceInteractionSession.AssistState) {
            preparado = try { desde(ctx, estado.assistContent, estado.assistStructure) } catch (_: Exception) { null }
            preparadoEn = System.currentTimeMillis()
            Registro.anotar(ctx, "Gestos", "Preparado con Inicio: ${preparado?.javaClass?.simpleName ?: "solo la imagen"}")
        }
        fun prepararImagen(bmp: android.graphics.Bitmap?) {
            if (bmp == null) return
            val o = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, o)
            preparadoImagen = o.toByteArray(); preparadoEn = System.currentTimeMillis()
        }
        /** Lo preparado en el último minuto (se usa una sola vez). */
        fun tomarPreparado(): Pair<Agarre?, ByteArray?>? {
            if (System.currentTimeMillis() - preparadoEn > 60_000 || (preparado == null && preparadoImagen == null)) return null
            val r = preparado to preparadoImagen
            preparado = null; preparadoImagen = null; preparadoEn = 0
            return r
        }

        fun captura(bmp: android.graphics.Bitmap?) {
            val cb = alCapturar ?: return
            alCapturar = null
            if (bmp == null) return
            val o = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, o)
            cb(o.toByteArray())
        }

        /** Pide a Android el contenido de la app en pantalla. Responde con null si JARVIS no es el asistente o la app no comparte nada. */
        fun pedir(ctx: Context, alTerminar: (Agarre?) -> Unit) {
            val vs = JarvisVoiceService.actual
            if (vs == null) {
                Registro.anotar(ctx, "Gestos", "Agarre: Android no tiene conectado al asistente (elegido en ajustes: ${if (esAsistente(ctx)) "sí" else "no"})")
                alTerminar(null); return
            }
            esperando = alTerminar
            vs.agarrar()
        }

        fun pendiente() = esperando != null

        /** Lo que dice Ajustes: si JARVIS es el asistente digital elegido. */
        fun esAsistente(ctx: Context): Boolean = try {
            android.service.voice.VoiceInteractionService.isActiveService(ctx,
                android.content.ComponentName(ctx, JarvisVoiceService::class.java))
        } catch (_: Exception) { false }

        /** Plazo vencido: se contesta «nada» para que el gesto siga con la imagen de respaldo. */
        fun cancelar() { val cb = esperando ?: return; esperando = null; cb(null) }

        /** Lo llama la sesión del asistente cuando Android entrega (o no) el contenido. */
        fun entregar(ctx: Context, estado: VoiceInteractionSession.AssistState?) {
            val cb = esperando ?: return
            esperando = null
            if (estado != null) Registro.anotar(ctx, "Gestos", "Android respondió: app ${estado.assistStructure?.activityComponent?.packageName ?: "?"}, " +
                "contenido ${if (estado.assistContent == null) "no" else "sí"}, estructura ${if (estado.assistStructure == null) "no" else "sí"}")
            else Registro.anotar(ctx, "Gestos", "Android no respondió a tiempo")
            val a = try { estado?.let { desde(ctx, it.assistContent, it.assistStructure) } } catch (e: Exception) {
                Registro.anotar(ctx, "Gestos", "ERROR al leer lo agarrado: ${e.javaClass.simpleName}"); null }
            Registro.anotar(ctx, "Gestos", "Agarrado: ${a?.let { it.javaClass.simpleName } ?: "la app no compartió nada (va la captura)"}")
            cb(a)
        }

        private fun desde(ctx: Context, c: AssistContent?, s: AssistStructure?): Agarre? {
            val titulo = s?.let { st -> (0 until st.windowNodeCount).firstNotNullOfOrNull { st.getWindowNodeAt(it).title?.toString()?.takeIf { t -> t.isNotBlank() } } }
            c?.webUri?.toString()?.takeIf { it.startsWith("http") }?.let { return Enlace(it, titulo) }
            c?.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) {
                    val it = clip.getItemAt(i)
                    it.uri?.let { u -> legible(ctx, u)?.let { n -> return Archivo(u, n) } }
                }
                for (i in 0 until clip.itemCount) {
                    val t = clip.getItemAt(i).text?.toString()?.trim()
                    if (!t.isNullOrEmpty()) return if (Regex("^https?://\\S+$").matches(t)) Enlace(t, titulo) else Texto(t)
                }
            }
            c?.intent?.data?.toString()?.takeIf { it.startsWith("http") }?.let { return Enlace(it, titulo) }
            c?.intent?.data?.let { u -> if (u.scheme == "content") legible(ctx, u)?.let { n -> return Archivo(u, n) } }
            return null
        }

        /** Nombre del archivo si JARVIS lo puede leer (la otra app tiene que haberle dado permiso). */
        private fun legible(ctx: Context, u: Uri): String? = try {
            ctx.contentResolver.openInputStream(u)?.use { it.read() }
            ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: u.lastPathSegment ?: "archivo"
        } catch (_: Exception) { null }
    }
}
