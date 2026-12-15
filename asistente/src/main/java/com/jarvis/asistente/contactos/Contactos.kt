package com.jarvis.asistente.contactos

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import com.jarvis.asistente.ordenes.Interprete
import org.json.JSONObject

/** Un contacto ya elegido: nombre para decir en voz alta, teléfono y número de WhatsApp (si lo tiene). */
data class Contacto(val id: Long, val nombre: String, val telefono: String?, val whatsapp: String?)

/**
 * Busca contactos por nombre o por apodo. Los apodos («mamá» → María López) se cargan en la app y
 * quedan solo en el teléfono. Nada de esto va al registro.
 */
object Contactos {
    private const val MIME_WHATSAPP = "vnd.android.cursor.item/vnd.com.whatsapp.profile"

    fun hayPermiso(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    // ---------- Apodos ----------
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("apodos", Context.MODE_PRIVATE)

    /** apodo (normalizado) → (id del contacto, nombre). */
    fun apodos(ctx: Context): Map<String, Pair<Long, String>> =
        prefs(ctx).all.mapNotNull { (k, v) ->
            try { val j = JSONObject(v as String); k to (j.getLong("id") to j.getString("nombre")) } catch (_: Exception) { null }
        }.toMap()

    fun guardarApodo(ctx: Context, apodo: String, id: Long, nombre: String) {
        val k = limpiarNombre(apodo)
        if (k.isEmpty()) return
        prefs(ctx).edit().putString(k, JSONObject().put("id", id).put("nombre", nombre).toString()).apply()
    }

    fun borrarApodo(ctx: Context, apodo: String) = prefs(ctx).edit().remove(apodo).apply()

    /** «a mi mamá» → «mama»; «el tío Juan» → «tio juan». */
    fun limpiarNombre(s: String): String =
        Interprete.normalizar(s).replace(Regex("^(a |al |con |para )"), "")
            .replace(Regex("^(mi |mis |el |la |los |las |don |dona )"), "").trim()

    // ---------- Búsqueda ----------
    fun buscar(ctx: Context, dicho: String): Contacto? {
        if (!hayPermiso(ctx)) return null
        val q = limpiarNombre(dicho)
        if (q.isEmpty()) return null
        val ap = apodos(ctx)
        ap[q]?.let { (id, nombre) -> return cargar(ctx, id, nombre) }
        // «mi primo Juan», «a mamá por favor»: un apodo que aparece dentro de lo dicho.
        ap.entries.filter { Regex("\\b${Regex.escape(it.key)}\\b").containsMatchIn(q) }.maxByOrNull { it.key.length }
            ?.let { return cargar(ctx, it.value.first, it.value.second) }

        // Recorre los contactos con teléfono y se queda con el que mejor coincide.
        var mejor: Pair<Long, String>? = null
        var mejorPuntos = 0
        val palabras = q.split(" ")
        ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            "${ContactsContract.Contacts.HAS_PHONE_NUMBER} = 1", null, null)?.use { c ->
            while (c.moveToNext()) {
                val nombre = c.getString(1) ?: continue
                val n = Interprete.normalizar(nombre)
                val ws = n.split(" ")
                val puntos = when {
                    n == q -> 100
                    ws.first() == q -> 60                       // «Juan» → «Juan Pérez»
                    palabras.all { p -> ws.any { it == p } } -> 50  // todas las palabras dichas
                    n.startsWith(q) -> 40
                    palabras.all { p -> ws.any { it.startsWith(p) } } -> 30
                    // Lo dicho trae palabras de más: alcanza con que alguna (de 3+ letras) sea un nombre del contacto.
                    palabras.any { p -> p.length >= 3 && ws.any { it == p } } -> 10 + palabras.count { p -> ws.any { it == p } }
                    else -> 0
                }
                if (puntos > mejorPuntos) { mejorPuntos = puntos; mejor = c.getLong(0) to nombre }
            }
        }
        return mejor?.let { cargar(ctx, it.first, it.second) }
    }

    private fun cargar(ctx: Context, id: Long, nombre: String): Contacto {
        var telefono: String? = null
        var primario = false
        var movil = false
        ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.TYPE),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?", arrayOf(id.toString()), null)?.use { c ->
            while (c.moveToNext()) {
                val num = c.getString(0) ?: continue
                val esPrimario = c.getInt(1) != 0
                val esMovil = c.getInt(2) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                // Preferencia: el marcado como predeterminado, después el móvil, después el primero.
                if (telefono == null || (esPrimario && !primario) || (!primario && esMovil && !movil)) {
                    telefono = num; primario = esPrimario; movil = esMovil
                }
            }
        }
        // WhatsApp guarda en los contactos su propio número en formato internacional («549351…@s.whatsapp.net»).
        var wa: String? = null
        ctx.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.DATA1),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(id.toString(), MIME_WHATSAPP), null)?.use { c ->
            if (c.moveToFirst()) wa = c.getString(0)?.substringBefore("@")?.filter { it.isDigit() }?.takeIf { it.length >= 8 }
        }
        return Contacto(id, nombre, telefono, wa)
    }
}
