package com.jarvis.asistente.servicio

import android.content.Context
import android.os.Handler

/** Lo que [JarvisService] les presta a los modos largos (dictado, crear rutinas): oído, voz y final. */
interface Anfitrion {
    val ctx: Context
    val handler: Handler
    /** false = la escucha se apagó o se pausó: el modo tiene que cortar. */
    fun vivo(): Boolean
    /** Escucha una frase (hilo principal). [largo]: pausas más largas y puntuación, para dictar. */
    fun escuchar(largo: Boolean, alTerminar: (String?) -> Unit)
    fun dejarDeEscuchar()
    /** Dice la frase y espera a que termine. Fuera del hilo principal. */
    fun decir(texto: String)
    /** Termina el modo: dice la frase (si hay) y vuelve a la escucha normal. */
    fun terminar(frase: String?)
}
