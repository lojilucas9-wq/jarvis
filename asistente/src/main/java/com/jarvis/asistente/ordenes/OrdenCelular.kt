package com.jarvis.asistente.ordenes

/** Redes que JARVIS sabe abrir en un lugar concreto. [perfil] y [buscar] son direcciones con {q}; null = esa red no lo permite. */
enum class Red(val nombre: String, val paquete: String, val perfil: String?, val buscar: String?, val publicar: String? = null) {
    INSTAGRAM("Instagram", "com.instagram.android", "https://www.instagram.com/{q}/", "https://www.instagram.com/explore/search/keyword/?q={q}"),
    FACEBOOK("Facebook", "com.facebook.katana", "https://www.facebook.com/{q}", "https://www.facebook.com/search/top?q={q}"),
    TIKTOK("TikTok", "com.zhiliaoapp.musically", "https://www.tiktok.com/@{q}", "https://www.tiktok.com/search?q={q}"),
    X("X", "com.twitter.android", "https://x.com/{q}", "https://x.com/search?q={q}", "https://x.com/intent/post?text={q}"),
    THREADS("Threads", "com.instagram.barcelona", "https://www.threads.net/@{q}", "https://www.threads.net/search?q={q}", "https://www.threads.net/intent/post?text={q}"),
    YOUTUBE("YouTube", "com.google.android.youtube", "https://www.youtube.com/@{q}", "https://www.youtube.com/results?search_query={q}"),
    TELEGRAM("Telegram", "org.telegram.messenger", "https://t.me/{q}", null),
    LINKEDIN("LinkedIn", "com.linkedin.android", "https://www.linkedin.com/in/{q}", "https://www.linkedin.com/search/results/all/?keywords={q}");

    companion object {
        /** Cómo las escribe el reconocedor (ya normalizado). */
        const val DICHAS = "instagram|insta|facebook|face|feis|tiktok|tik tok|twitter|tuiter|equis|x|threads|treds|youtube|you tube|telegram|linkedin|linked in"
        fun de(t: String): Red? = when (t.trim()) {
            "instagram", "insta" -> INSTAGRAM; "facebook", "face", "feis" -> FACEBOOK; "tiktok", "tik tok" -> TIKTOK
            "twitter", "tuiter", "equis", "x" -> X; "threads", "treds" -> THREADS; "youtube", "you tube" -> YOUTUBE
            "telegram" -> TELEGRAM; "linkedin", "linked in" -> LINKEDIN; else -> null
        }
    }
}

/** Interruptores que Android no deja tocar a una app: JARVIS abre el panel y el señor lo toca. */
enum class Panel(val nombre: String) { WIFI("el Wi‑Fi"), BLUETOOTH("el Bluetooth"), DATOS("los datos móviles"), AVION("el modo avión"), NFC("el NFC"),
    UBICACION("la ubicación"), COMPARTIR("el punto de acceso"), AHORRO("el ahorro de batería") }

/** Órdenes para manejar el celular: dictado, redes, mapas, agenda, llamadas, grabaciones, ajustes, pantalla y rutinas. */
sealed class OrdenCelular(riesgo: Riesgo, tipo: String) : Orden(riesgo, tipo) {
    /** Las tres primeras son conversaciones largas: las atiende JarvisService, no [Acciones]. */
    class Dictar(val titulo: String?) : OrdenCelular(Riesgo.MEDIO, "dictar documento")
    class SeguirDocumento(val nombre: String?) : OrdenCelular(Riesgo.MEDIO, "seguir documento")
    class CrearRutina(val nombre: String) : OrdenCelular(Riesgo.MEDIO, "crear rutina")

    class AbrirDocumento(val nombre: String?) : OrdenCelular(Riesgo.MEDIO, "abrir documento")
    object ListarDocumentos : OrdenCelular(Riesgo.MEDIO, "listar documentos")
    class RedPerfil(val red: Red, val quien: String) : OrdenCelular(Riesgo.MEDIO, "perfil en red")
    class RedBuscar(val red: Red, val que: String) : OrdenCelular(Riesgo.MEDIO, "buscar en red")
    /** Deja la publicación armada en la app; el señor toca Publicar. */
    class PublicarImagen(val red: Red, val captura: Boolean) : OrdenCelular(Riesgo.MEDIO, "preparar publicación")
    class PublicarTexto(val red: Red, val texto: String) : OrdenCelular(Riesgo.MEDIO, "preparar publicación")
    class Navegar(val destino: String) : OrdenCelular(Riesgo.MEDIO, "navegar")
    class MapaBuscar(val que: String) : OrdenCelular(Riesgo.MEDIO, "buscar en el mapa")
    class CrearCita(val cuando: Long, val titulo: String) : OrdenCelular(Riesgo.MEDIO, "crear cita")
    /** [dia] = días desde hoy. */
    class LeerAgenda(val dia: Int) : OrdenCelular(Riesgo.MEDIO, "leer agenda")
    object Atender : OrdenCelular(Riesgo.BAJO, "atender llamada")
    object Cortar : OrdenCelular(Riesgo.BAJO, "cortar llamada")
    class Video(val segundos: Int?, val selfie: Boolean) : OrdenCelular(Riesgo.MEDIO, "video")
    class GrabarAudio(val empezar: Boolean) : OrdenCelular(Riesgo.MEDIO, "grabar audio")
    /** Uno solo de los tres: [delta] ±1, [nivel] 0–100 o [auto]. */
    class Brillo(val delta: Int = 0, val nivel: Int? = null, val auto: Boolean? = null) : OrdenCelular(Riesgo.BAJO, "brillo")
    class Giro(val si: Boolean) : OrdenCelular(Riesgo.BAJO, "giro de pantalla")
    class TiempoPantalla(val segundos: Int) : OrdenCelular(Riesgo.BAJO, "tiempo de pantalla")
    class Interruptor(val panel: Panel) : OrdenCelular(Riesgo.MEDIO, "abrir interruptor")
    /** modo = sonido, vibrar o silencio. */
    class Timbre(val modo: String) : OrdenCelular(Riesgo.BAJO, "timbre")
    /** que = leer, resumir, traducir o preguntar. */
    class Pantalla(val que: String, val detalle: String? = null) : OrdenCelular(Riesgo.MEDIO, "pantalla: $que")
    class HacerRutina(val nombre: String) : OrdenCelular(Riesgo.MEDIO, "rutina")
    object ListarRutinas : OrdenCelular(Riesgo.BAJO, "listar rutinas")
    class BorrarRutina(val nombre: String) : OrdenCelular(Riesgo.MEDIO, "borrar rutina")
}
