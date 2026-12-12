"""Textos para generar muestras sintéticas de la palabra «Jarvis»."""

# Voces de Piper en español. Se escribe como suena en el Río de la Plata y en el resto de Latinoamérica.
POSITIVOS_ES = ["Yarvis", "Yárvis", "Sharvis", "Shárvis", "Llarvis", "Yarvis.", "Sharvis!", "¡Yarvis!", "Yarvis?", "Djarvis"]
# Voces en inglés (muchos hablantes distintos): pronunciación original.
POSITIVOS_EN = ["Jarvis", "Jarvis!", "Jarvis?", "Jarvis.", "Jaarvis"]

# Palabras y frases parecidas que NO deben activar al asistente.
ADVERSARIOS_ES = [
    "Javier", "Yamil", "Garbis", "Marvis", "Carlos", "jarabe", "jardín", "largo", "Yaris", "Arbis",
    "ya vi", "ya vas", "ya vino", "barbis", "garbanzo", "charla", "Charly", "jarra", "llaves", "Lavis",
    "Travis", "Harvis", "Marvin", "Darwin", "Mar del Plata", "servis", "Paris", "Davis", "Narvaez", "Chavis",
    "ya te vi", "yo vi", "yerba", "sharpie", "ya está", "va a ir", "no sé", "a ver", "Clarín", "Lars",
    "arvejas", "Yarbas", "ya mismo", "vamos", "Jarabe de palo", "Mar y sol", "galletas", "sarmiento", "Jairo",
]
ADVERSARIOS_EN = [
    "Travis", "Marvin", "Harvey", "service", "nervous", "Charles", "Jarred", "jar of", "Davis", "Paris",
    "Jasmine", "Jervis", "jars", "artist", "carcass", "Jarvik", "harvest", "Jason", "Mavis", "Chavez",
    "hey there", "service desk", "Jack is", "Jarvisville",
]

# Frases comunes en español como habla de fondo (televisión, conversación).
FRASES_ES = [
    "Buenos días, ¿cómo estás?", "Hoy va a llover por la tarde.", "¿Pasamos por el supermercado?",
    "Mañana tengo que trabajar temprano.", "El partido empieza a las nueve.", "No encuentro las llaves del auto.",
    "Llamame cuando llegues.", "¿Qué querés comer esta noche?", "Las noticias de hoy son preocupantes.",
    "El colectivo viene lleno a esta hora.", "Ayer fuimos a la casa de mi abuela.", "Poné la pava para el mate.",
    "Hace mucho frío en Buenos Aires.", "Ese jugador hizo un gol increíble.", "Tenemos que pagar la luz este mes.",
    "¿Viste la película que te recomendé?", "El perro no para de ladrar.", "Voy a ver si consigo turno con el médico.",
    "La reunión se pasó para el jueves.", "Comprá pan y leche, por favor.", "El dólar volvió a subir.",
    "Que tengas un buen fin de semana.", "Necesito cargar el celular.", "¿A qué hora cierra la farmacia?",
    "Estamos en vivo desde el estadio.", "Y ahora, el pronóstico extendido.", "Sigan con nosotros después de la pausa.",
    "Esta receta lleva harina, huevos y azúcar.", "Te mando un mensaje más tarde.", "Hay mucho tráfico en la avenida.",
    "El presidente habló esta mañana en conferencia de prensa.", "Las temperaturas bajarán durante la noche.",
    "No me acuerdo dónde dejé los anteojos.", "Mirá lo que encontré en el cajón.", "Vamos a llegar tarde otra vez.",
    "La serie tiene tres temporadas.", "Hay que regar las plantas.", "¿Me prestás tu cargador?",
    "El tren está demorado por obras.", "Gracias por venir a la fiesta.", "Esta canción me encanta.",
    "Quedamos a las ocho en la esquina.", "Abrí la ventana que hace calor.", "El sábado hay asado en casa.",
    "Mi hermano se muda a Córdoba.", "Hoy juega la selección.", "La economía sigue complicada.",
    "Bajá el volumen de la tele.", "Apagá la luz cuando salgas.", "¿Ya hiciste la tarea?",
]
FRASES_EN = [
    "Good morning, how are you today?", "The weather will be cloudy this afternoon.", "We'll be right back after the break.",
    "Breaking news from the capital tonight.", "I think we should leave a bit earlier.", "Thanks for watching, see you next week.",
    "The meeting has been moved to Thursday.", "Can you pass me the remote?", "This recipe needs flour and two eggs.",
    "The match ended in a draw.", "Turn left at the next intersection.", "I'll call you back in five minutes.",
]


def palabras(idioma, n=5000):
    """Palabras frecuentes (paquete wordfreq) como negativos: enseñan que «fin de palabra» no es «Jarvis»."""
    try:
        from wordfreq import top_n_list
    except ImportError:
        return []
    lista = [w for w in top_n_list(idioma, n + 500) if w.isalpha() and len(w) >= 2 and "arvi" not in w]
    return lista[:n]
