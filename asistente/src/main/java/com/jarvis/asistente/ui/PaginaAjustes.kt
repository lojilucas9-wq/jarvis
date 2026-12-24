package com.jarvis.asistente.ui

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import com.jarvis.asistente.BuildConfig
import com.jarvis.asistente.MainActivity
import com.jarvis.asistente.cerebro.Gemini
import com.jarvis.asistente.clima.Clima
import com.jarvis.asistente.tele.Tele
import com.jarvis.asistente.modelos.Modelos
import com.jarvis.asistente.servicio.JarvisService
import com.jarvis.asistente.util.Claves
import com.jarvis.asistente.util.Registro
import com.jarvis.asistente.util.Resumen
import com.jarvis.asistente.voz.Habla
import com.jarvis.asistente.voz.VozDueno
import com.jarvis.asistente.voz.VozGemini
import com.jarvis.asistente.voz.VozPropia
import com.jarvis.asistente.ordenes.Frases
import kotlin.concurrent.thread

/** Pestaña Ajustes: escucha, voz y modelos, Gemini, clima, permisos y registro, en grupos. */
class PaginaAjustes(private val a: MainActivity) {
    companion object {
        const val COLAB = "https://colab.research.google.com/github/lojilucas9-wq/jarvis/blob/main/voz_propia/clonar_voz_jarvis.ipynb"
    }
    private val pz = a.pz

    fun vista(): View {
        val raiz = pz.columna()
        raiz.addView(pz.encabezado("Configuración", "Ajustes"))
        val col = pz.columna().apply { setPadding(pz.dp(18), 0, pz.dp(18), pz.dp(20)) }
        raiz.addView(col)

        val activo = JarvisService.activo
        pz.grupo(col, "Escucha",
            pz.filaLista("JARVIS escuchando", if (activo) "Encendido · también desde los ajustes rápidos" else "Apagado",
                pz.Interruptor(activo, "Encender o apagar la escucha") { si -> if (si) a.encenderEscucha() else a.apagarEscucha() }, ultimo = true))

        val hayVoz = VozDueno.registrada(a)
        val soloMia = VozDueno.activa(a)
        val sens = VozDueno.sensibilidad(a)
        pz.grupo(col, "Reconocer mi voz",
            pz.filaLista("Obedecer solo a mi voz", when {
                !hayVoz -> "Primero registre su voz (abajo)"
                !soloMia -> "Apagado: obedece a cualquiera"
                !VozDueno.revisaOrdenes(a) -> "A los demás les dice «Hola, extraño». Reconoce quién dice «Jarvis», no quién da la orden; por eso la escucha continua queda en pausa"
                else -> "A los demás les dice «Hola, extraño»"
            }, pz.Interruptor(soloMia, "Obedecer solo a mi voz") { si ->
                if (si && !hayVoz) { a.aviso("Primero registre su voz."); a.refrescar(); return@Interruptor }
                VozDueno.activar(a, si); Registro.anotar(a, "Ajustes", "Solo mi voz ${if (si) "activado" else "desactivado"}"); a.refrescar()
                a.aviso("Se aplica desde el próximo «Jarvis».")
            }, colorSub = if (hayVoz) Tema.TEXTO_2 else Tema.CORAL),
            pz.filaLista(if (hayVoz) "Registrar de nuevo o probar" else "Registrar mi voz", "Un minuto, en un lugar sin ruido", pz.flecha(), ultimo = !hayVoz) {
                a.startActivity(android.content.Intent(a, RegistrarVozActivity::class.java)) },
            *(if (hayVoz) arrayOf(
                pz.filaLista("Sensibilidad", sens.titulo, pz.flecha()) {
                    val op = VozDueno.Sensibilidad.entries
                    a.dialogo().setTitle("Sensibilidad").setSingleChoiceItems(op.map { it.titulo }.toTypedArray(), op.indexOf(sens)) { d, i ->
                        VozDueno.setSensibilidad(a, op[i]); d.dismiss(); a.refrescar() }.setNegativeButton("Cancelar", null).show()
                },
                pz.filaLista("Borrar mi voz registrada", "JARVIS vuelve a obedecer a cualquiera", pz.flecha(), ultimo = true, colorSub = Tema.CORAL) {
                    a.dialogo().setTitle("¿Borrar la voz registrada?").setPositiveButton("Borrar") { _, _ -> VozDueno.borrar(a); a.refrescar() }
                        .setNegativeButton("Cancelar", null).show()
                }) else emptyArray()))

        pz.grupo(col, "Voz y modelos", *Modelos.Modelo.entries.mapIndexed { i, m -> filaModelo(m, i == Modelos.Modelo.entries.size - 1) }.toTypedArray())

        val hayClave = Claves.hay(a, Gemini.CLAVE)
        val vg = VozGemini.elegida(a) && hayClave
        val fijas = Habla.SALUDOS + Frases.SALUDOS_DEL_MOMENTO + Frases.FIJAS
        val nombreVoz = VozGemini.nombre(a)
        val descVoz = VozGemini.VOCES.firstOrNull { it.first == nombreVoz }?.second ?: ""
        val nPropia = VozPropia.cantidad(a)
        pz.grupo(col, "Mi voz (clonada)",
            pz.filaLista("Hablar con mi voz", if (nPropia == 0) "Todavía no importó su voz" else "$nPropia frases guardadas · lo demás lo dice Gemini o Dave",
                pz.Interruptor(VozPropia.elegida(a) && nPropia > 0, "Usar mi voz") { si ->
                    if (si && VozPropia.cantidad(a) == 0) { a.aviso("Primero importe el paquete de su voz."); a.refrescar(); return@Interruptor }
                    VozPropia.elegir(a, si); a.refrescar()
                }),
            pz.filaLista("1. Grabar mi voz", "8 frases leídas con calma, sin ruido", pz.flecha()) {
                a.startActivity(android.content.Intent(a, MiVozActivity::class.java)) },
            pz.filaLista("2. Clonarla en Google Colab", "Abre el cuaderno (gratis, en su cuenta de Google)", pz.flecha()) {
                a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(COLAB))) },
            pz.filaLista("3. Importar un paquete", "«jarvis_voz_paquete» (frases) o «jarvis_voz_piper» (voz entrenada)", pz.flecha()) { a.importarVoz() },
            pz.filaLista("Voz entrenada para lo demás", if (!VozPropia.hayPiper(a)) "Todavía no importó la voz Piper entrenada"
                else if (VozPropia.piperElegida(a)) "Las frases libres también con su timbre" else "Apagado: lo libre lo dice Gemini o Dave",
                pz.Interruptor(VozPropia.piperElegida(a) && VozPropia.hayPiper(a), "Usar mi voz entrenada") { si ->
                    if (si && !VozPropia.hayPiper(a)) { a.aviso("Primero importe «jarvis_voz_piper.zip»."); a.refrescar(); return@Interruptor }
                    VozPropia.elegirPiper(a, si); a.refrescar()
                }, ultimo = nPropia == 0 && !VozPropia.hayPiper(a)),
            *(if (nPropia > 0 || VozPropia.hayPiper(a)) arrayOf(pz.filaLista("Borrar mi voz", "Quita las frases importadas del teléfono", pz.flecha(), ultimo = true, colorSub = Tema.CORAL) {
                a.dialogo().setTitle("¿Borrar su voz?").setMessage("Se borran las frases y la voz entrenada del teléfono. Puede volver a importarlas.")
                    .setPositiveButton("Borrar") { _, _ -> VozPropia.borrar(a); VozPropia.elegir(a, false); VozPropia.borrarPiper(a); a.refrescar() }
                    .setNegativeButton("Cancelar", null).show()
            }) else emptyArray()))

        pz.grupo(col, "Voz de Gemini",
            pz.filaLista("Hablar con la voz de Gemini", if (!hayClave) "Falta la clave de Gemini (abajo)" else if (vg) "Si no se puede, habla Dave" else "Apagado: habla Dave",
                pz.Interruptor(vg, "Usar la voz de Gemini") { si ->
                    if (si && !Claves.hay(a, Gemini.CLAVE)) { a.aviso("Primero guarde su clave de Gemini."); a.refrescar(); return@Interruptor }
                    VozGemini.elegir(a, si); Registro.anotar(a, "Ajustes", "Voz de Gemini ${if (si) "activada" else "desactivada"}"); a.refrescar()
                }, colorSub = if (hayClave) Tema.TEXTO_2 else Tema.CORAL),
            pz.filaLista("Voz: $nombreVoz", "$descVoz · toque para elegir otra", pz.flecha()) { dialogoVoz() },
            pz.filaLista("Probar la voz", "Usa 1 de las ~10 frases gratis del día", pz.flecha()) {
                if (!hayClave) { a.aviso("Primero guarde su clave de Gemini."); return@filaLista }
                thread {
                    val t = "Buenas tardes, señor. JARVIS a su servicio."
                    val pcm = VozGemini.enCache(a, t) ?: VozGemini.generar(a, t, 30_000)
                    if (pcm == null) a.ui.post { a.aviso(if (VozGemini.sinCuota(a)) "Se terminó la cuota de hoy." else "Gemini no respondió.") }
                    else { val usaba = VozGemini.elegida(a); VozGemini.elegir(a, true); Habla.decir(a, t); VozGemini.elegir(a, usaba) }
                }
            },
            pz.filaLista("Preparar frases fijas · ${minOf(VozGemini.guardadas(a), fijas.size)} de ${fijas.size}",
                "Saludos, despedidas… quedan guardadas. Usa ~${(fijas.size + 7) / 8} pedidos del día", pz.flecha()) {
                if (!hayClave) { a.aviso("Primero guarde su clave de Gemini."); return@filaLista }
                a.aviso("Preparando frases con la voz $nombreVoz…")
                thread { VozGemini.prepararFijas(a, fijas) { msg -> a.ui.post { a.aviso(msg); a.refrescar() } } }
            },
            pz.filaLista("También frases nuevas", if (VozGemini.tambienNuevas(a)) "La hora, el clima… con Gemini mientras haya cuota (tarda ~2 s más)"
                else "Solo frases guardadas; lo nuevo lo dice Dave",
                pz.Interruptor(VozGemini.tambienNuevas(a), "Usar Gemini también en frases nuevas") { si -> VozGemini.setTambienNuevas(a, si); a.refrescar() },
                ultimo = true))

        pz.grupo(col, "Cerebro en la nube",
            pz.filaLista("Usar Gemini", "Gratis · si falla, responde Gemma",
                pz.Interruptor(Gemini.quiereActivo(a) && hayClave, "Usar Gemini") { si ->
                    if (si && !Claves.hay(a, Gemini.CLAVE)) { a.aviso("Primero guarde su clave de Gemini."); a.refrescar(); return@Interruptor }
                    Gemini.activar(a, si); Registro.anotar(a, "Ajustes", "Gemini ${if (si) "activado" else "desactivado"}")
                }),
            pz.filaLista("Compartir mi memoria con Gemini",
                if (Gemini.compartirMemoria(a)) "Gemini ve lo que JARVIS recuerda" else "Apagado: Gemini no ve lo que JARVIS recuerda",
                pz.Interruptor(Gemini.compartirMemoria(a), "Compartir memoria con Gemini") { si -> Gemini.setCompartirMemoria(a, si); a.refrescar() }),
            pz.filaLista("Clave de Gemini", if (hayClave) "Guardada y cifrada en el teléfono" else "Falta: es gratis en aistudio.google.com",
                pz.flecha(), ultimo = true, colorSub = if (hayClave) Tema.TEXTO_2 else Tema.CORAL) { dialogoClave() })

        val P = com.jarvis.asistente.puente.Puente
        P.alCambiar = { a.ui.post { a.refrescar() } }
        val dirPc = P.direccion(a)
        val nPc = P.emparejados(a)
        pz.grupo(col, "Computadora (Wi‑Fi)",
            pz.filaLista("Conexión con la computadora", if (P.encendido) (if (P.pcConectada()) "Encendida · computadora conectada" else "Encendida") else "Apagada · también por voz: «Jarvis, conectá la compu»",
                pz.Interruptor(P.encendido, "Conexión con la computadora") { si ->
                    if (si) { if (!P.encender(a)) a.aviso("No se pudo abrir la conexión.") } else P.apagar()
                    a.refrescar() }),
            pz.filaLista("1. En el navegador de la PC escriba", if (!P.encendido) "Encienda la conexión primero" else dirPc ?: "El teléfono no está en un Wi‑Fi", null,
                colorSub = if (P.encendido && dirPc != null) Tema.ORO else Tema.TEXTO_2),
            pz.filaLista("2. Código para emparejar", if (P.encendido) P.codigo.chunked(3).joinToString(" ") + " · sirve una vez, 15 minutos" else "—", null,
                colorSub = if (P.encendido) Tema.ORO else Tema.TEXTO_2),
            pz.filaLista("Equipos emparejados", if (nPc == 0) "Ninguno" else "$nPc · toque para olvidarlos", if (nPc > 0) pz.flecha() else null) {
                if (nPc > 0) a.dialogo().setTitle("¿Olvidar las computadoras?").setMessage("Tendrán que emparejarse de nuevo con un código.")
                    .setPositiveButton("Olvidar") { _, _ -> P.olvidarEquipos(a); a.refrescar() }.setNegativeButton("Cancelar", null).show()
            },
            pz.filaLista("Enviar el portapapeles a la PC", "Lo que copió en el teléfono aparece en la página", pz.flecha(), ultimo = true) {
                val t = a.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(a)?.toString()
                when {
                    t.isNullOrBlank() -> a.aviso("El portapapeles está vacío.")
                    nPc == 0 -> a.aviso("Primero empareje la computadora.")
                    !P.encendido && !P.encender(a) -> a.aviso("No se pudo abrir la conexión.")
                    else -> { P.enviarTexto(t); a.aviso("Enviado a la computadora.") }
                }
            })

        val modoAur = com.jarvis.asistente.voz.Auricular.modo(a)
        val hayAur = com.jarvis.asistente.voz.Auricular.conectado(a)
        pz.grupo(col, "Auriculares Bluetooth",
            pz.filaLista("Escuchar y hablar por el auricular", modoAur.titulo + if (hayAur) " · auricular conectado" else " · ninguno conectado", pz.flecha()) {
                val modos = com.jarvis.asistente.voz.Auricular.Modo.entries
                a.dialogo().setTitle("Auriculares Bluetooth")
                    .setSingleChoiceItems(modos.map { it.titulo }.toTypedArray(), modos.indexOf(modoAur)) { d, i ->
                        com.jarvis.asistente.voz.Auricular.setModo(a, modos[i]); d.dismiss(); a.refrescar()
                        a.aviso("Se aplica la próxima vez que JARVIS abra el micrófono.")
                    }.setNegativeButton("Cancelar", null).show()
            },
            pz.filaLista("Cómo funciona", "«Solo al hablar»: «Jarvis» lo oye el teléfono y la charla sigue por el auricular. «Siempre»: también «Jarvis» por el auricular, pero la música suena como una llamada mientras esté conectado.",
                null, ultimo = true))

        pz.grupo(col, "Gestos con la mano",
            pz.filaLista("Siempre listos", "Con la computadora emparejada, al desbloquear la cámara de adelante mira su mano: palma → puño agarra lo que tiene abierto, abrir la mano lo suelta en la PC. Se apaga con la pantalla. Gasta batería y muestra el punto verde de cámara.",
                pz.Interruptor(com.jarvis.asistente.gestos.GestosService.siempreListos(a), "Gestos siempre listos") { si ->
                    com.jarvis.asistente.gestos.GestosService.setSiempreListos(a, si); a.refrescar() }, ultimo = true))

        pz.grupo(col, "Escucha continua",
            pz.filaLista("Sin repetir «Jarvis»", "Después del primer «Jarvis» sigue atento hasta que lo apague. Sin «Jarvis» solo hace órdenes claras; con música sonando vuelve a pedirlo. Gasta más batería.",
                pz.Interruptor(com.jarvis.asistente.servicio.JarvisService.continua(a), "Escucha continua") { si ->
                    com.jarvis.asistente.servicio.JarvisService.setContinua(a, si); a.refrescar() }, ultimo = true))

        val pant = com.jarvis.asistente.pantalla.Pantalla
        val docs = com.jarvis.asistente.documentos.Documentos
        val R = com.jarvis.asistente.rutinas.Rutinas
        val listaDocs = try { docs.lista(a) } catch (_: Exception) { emptyList() }
        val listaRut = R.lista(a)
        pz.grupo(col, "Pantalla, documentos y rutinas",
            pz.filaLista("Compartir la pantalla con Gemini", if (pant.compartir(a)) "Al pedirle resumir o traducir la pantalla, ese texto va a Gemini. No lo use con datos privados a la vista."
                else "Apagado: leerla en voz alta se hace en el teléfono; resumir y traducir, solo con Gemma",
                pz.Interruptor(pant.compartir(a), "Compartir la pantalla con Gemini") { si -> pant.setCompartir(a, si); a.refrescar() }),
            pz.filaLista("Documentos dictados", if (listaDocs.isEmpty()) "Diga: «Jarvis, abrí un documento de Word»" else "${listaDocs.size} · Documentos/JARVIS · toque para abrir uno",
                if (listaDocs.isEmpty()) null else pz.flecha()) {
                if (listaDocs.isNotEmpty()) a.dialogo().setTitle("Documentos").setItems(listaDocs.map { it.nombre }.toTypedArray()) { _, i ->
                    if (!docs.abrir(a, listaDocs[i])) a.aviso("No hay una app para abrir documentos de Word.") }.setNegativeButton("Cerrar", null).show()
            },
            pz.filaLista("Rutinas", if (listaRut.isEmpty()) "Diga: «Jarvis, creá la rutina estudio»" else listaRut.joinToString(" · ") { it.nombre } + " · toque para ver o borrar",
                if (listaRut.isEmpty()) null else pz.flecha(), ultimo = true) {
                if (listaRut.isNotEmpty()) a.dialogo().setTitle("Rutinas").setItems(listaRut.map { "${it.nombre} (${it.cuandoTexto()})" }.toTypedArray()) { _, i ->
                    val r = listaRut[i]
                    a.dialogo().setTitle(r.nombre).setMessage(r.cuandoTexto() + "\n\n" + r.pasos.joinToString("\n") { "• $it" })
                        .setPositiveButton("Borrar") { _, _ -> R.quitar(a, r.nombre); a.refrescar() }.setNegativeButton("Cerrar", null).show()
                }.setNegativeButton("Cerrar", null).show()
            })

        pz.grupo(col, "Personalidad",
            pz.filaLista("Comentarios propios", "Madrugada, batería, cargador, buenos días con el clima y 2 h de pantalla · hasta ${com.jarvis.asistente.servicio.Comentarios.MAX_DIA} por día; nunca con no molestar",
                pz.Interruptor(com.jarvis.asistente.servicio.Comentarios.activos(a), "Comentarios propios") { si ->
                    com.jarvis.asistente.servicio.Comentarios.setActivos(a, si); a.refrescar() }, ultimo = true))

        val lugar = Clima.lugar(a)
        pz.grupo(col, "Clima",
            pz.filaLista("Ciudad", lugar?.let { "${it.nombre}, ${it.detalle}" } ?: "Sin elegir", pz.flecha(),
                colorSub = if (lugar == null) Tema.CORAL else Tema.TEXTO_2) { dialogoCiudad() },
            pz.filaLista("Probar el clima", "JARVIS lo dice en el despertador", pz.flecha(), ultimo = true) {
                thread { val t = try { Clima.hoy(a) ?: "Primero elija una ciudad." } catch (e: Exception) { "No se pudo: ${e.message}" }
                    a.ui.post { a.aviso(t) } }
            })

        val emisor = Tele.hayEmisor(a)
        val proto = Tele.protocolo(a)
        fun probarTele(tecla: Tele.Tecla) = thread {
            val r = try { Tele.enviar(a, tecla); null } catch (e: Exception) { "No se pudo: ${e.message}" }
            if (r != null) a.ui.post { a.aviso(r) }
        }
        pz.grupo(col, "Televisor",
            pz.filaLista("Infrarrojo", if (emisor) "Este teléfono tiene emisor" else "Este teléfono no tiene emisor infrarrojo", pz.listo(emisor),
                colorSub = if (emisor) Tema.TEXTO_2 else Tema.CORAL),
            pz.filaLista("Protocolo Philips: $proto", if (proto == "RC6") "El de los televisores de los últimos años. Toque para usar RC5 (más viejos)"
                else "El de los televisores más viejos. Toque para volver a RC6", pz.flecha()) {
                Tele.setProtocolo(a, if (proto == "RC6") "RC5" else "RC6"); a.refrescar() },
            pz.filaLista("Probar: subir volumen", "Apunte el teléfono al televisor", pz.flecha()) { probarTele(Tele.Tecla.VOL_MAS) },
            pz.filaLista("Probar: encender / apagar", "Si no responde, cambie el protocolo", pz.flecha()) { probarTele(Tele.Tecla.ENCENDER) },
            pz.filaLista("Probar: canal siguiente", "Con la tele en un canal de aire o cable", pz.flecha()) { probarTele(Tele.Tecla.CANAL_MAS) },
            pz.filaLista("Probar: Netflix", "Abre Netflix en la tele", pz.flecha(), ultimo = true) { probarTele(Tele.Tecla.NETFLIX) })

        val perms = a.permisos()
        val necesarios = perms.filter { !it.manual }
        pz.grupo(col, "Permisos · ${necesarios.count { it.ok }} de ${necesarios.size}", *perms.mapIndexed { i, p ->
            pz.filaLista(p.nombre, p.motivo, if (p.manual) pz.flecha() else pz.listo(p.ok), ultimo = i == perms.size - 1,
                colorSub = if (p.ok) Tema.TEXTO_2 else Tema.CORAL) { p.pedir() }
        }.toTypedArray())

        val prefs = a.getSharedPreferences("jarvis", android.content.Context.MODE_PRIVATE)
        pz.grupo(col, "Registro",
            pz.filaLista("Compartir resumen del día", "Corto y sin contenido privado", pz.flecha()) {
                a.compartir("Compartir resumen", Resumen.hacer(Registro.leer(a)))
            },
            pz.filaLista("Compartir registro completo", "Para buscar errores", pz.flecha()) { a.compartir("Compartir registro", Registro.leer(a)) },
            pz.filaLista("Sus marcas", "${prefs.getInt("bienUso", 0)} funcionó · ${prefs.getInt("malUso", 0)} no funcionó", null),
            pz.filaLista("Borrar registro", null, pz.flecha(), ultimo = true) {
                a.dialogo().setTitle("¿Borrar el registro?").setMessage("Se pierde el historial de esta semana de prueba.")
                    .setPositiveButton("Borrar") { _, _ -> Registro.borrar(a); a.aviso("Registro borrado.") }
                    .setNegativeButton("Cancelar", null).show()
            })

        col.addView(pz.mono("JARVIS ${BuildConfig.VERSION_NAME} · firma ${a.huellaFirma()} · abierto ${a.aperturas} veces", 11f, Tema.TEXTO_2)
            .apply { gravity = Gravity.CENTER }, pz.lp(arriba = 16))
        return raiz
    }

    private fun filaModelo(m: Modelos.Modelo, ultimo: Boolean): View {
        val ok = Modelos.instalado(a, m)
        val enCurso = a.progreso[m]
        val nombre = if (m == Modelos.Modelo.VOZ_DAVE) "Voz «Dave»" else "Cerebro local Gemma"
        val sub = enCurso ?: if (ok) "Descargado · ${Modelos.ocupaMb(a, m)} MB" else "No descargado · ${m.tamano} · solo con Wi-Fi"
        return pz.filaLista(nombre, sub, pz.listo(ok), ultimo, colorSub = if (ok || enCurso != null) Tema.TEXTO_2 else Tema.CORAL) {
            if (enCurso != null && !enCurso.startsWith("Error")) return@filaLista
            val opciones = if (ok) {
                if (m == Modelos.Modelo.VOZ_DAVE) arrayOf("Probar la voz", "Borrar") else arrayOf("Borrar")
            } else arrayOf("Descargar (${m.tamano})")
            a.dialogo().setTitle(nombre).setItems(opciones) { _, i ->
                when (opciones[i]) {
                    "Probar la voz" -> thread { val v = Habla.decir(a, "Hola, soy Jarvis. Así suena mi voz."); Registro.anotar(a, "Voz", "Prueba de voz con $v") }
                    "Borrar" -> { Modelos.borrar(a, m); Registro.anotar(a, "Modelos", "Borrado: ${m.name}"); a.refrescar() }
                    else -> a.descargar(m)
                }
            }.show()
        }
    }

    private fun dialogoClave() {
        val campo = EditText(a).apply {
            hint = "Pegue aquí su clave de Gemini"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        a.dialogo().setTitle("Clave de Gemini")
            .setMessage("Es gratis: aistudio.google.com → «Get API key». Usa el plan gratuito de Google: lo que se le envía puede usarse para mejorar sus productos. La clave se guarda cifrada y nunca va al registro.")
            .setView(a.marcoCampo(campo))
            .setPositiveButton("Guardar") { _, _ ->
                val k = campo.text.toString().trim()
                if (k.length < 20) { a.aviso("Esa clave parece incompleta."); return@setPositiveButton }
                Claves.guardar(a, Gemini.CLAVE, k)
                Registro.anotar(a, "Ajustes", "Clave de Gemini guardada (cifrada)"); a.refrescar()
            }
            .setNeutralButton("Probar") { _, _ ->
                thread {
                    val r = try { Gemini.nuevaCharla(); Gemini.pensar(a, "Responde en español, en una frase, como el mayordomo JARVIS. Formato JSON {\"respuesta\":\"...\"}", "Hola, ¿me escuchas?")
                        .let { "Respondió (${Gemini.ultimoModelo}): $it" } } catch (e: Exception) { "No respondió: ${e.message}" }
                    a.ui.post { a.aviso(r) }
                }
            }
            .setNegativeButton("Borrar clave") { _, _ -> Claves.borrarTodas(a); Gemini.activar(a, false); a.refrescar() }
            .show()
    }

    private fun dialogoVoz() {
        val voces = VozGemini.VOCES
        val actual = voces.indexOfFirst { it.first == VozGemini.nombre(a) }
        a.dialogo().setTitle("Voz de Gemini")
            .setSingleChoiceItems(voces.map { "${it.first} · ${it.second}" }.toTypedArray(), actual) { d, i ->
                VozGemini.setNombre(a, voces[i].first); d.dismiss(); a.refrescar()
                a.aviso("Elegida ${voces[i].first}. Pruébela o prepare las frases con esta voz.")
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun dialogoCiudad() {
        val campo = EditText(a).apply { hint = "Ciudad, por ejemplo: Córdoba" }
        a.dialogo().setTitle("Ciudad para el clima")
            .setMessage("Se usa Open-Meteo (gratis, sin cuenta). Solo se envía el nombre de la ciudad; no se usa el GPS.")
            .setView(a.marcoCampo(campo))
            .setPositiveButton("Buscar") { _, _ -> buscarCiudad(campo.text.toString()) }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun buscarCiudad(nombre: String) {
        if (nombre.isBlank()) return
        thread {
            val r = try { Clima.buscar(nombre) } catch (_: Exception) { a.ui.post { a.aviso("No se pudo buscar (¿hay internet?)") }; return@thread }
            a.ui.post {
                if (r.isEmpty()) { a.aviso("No encontré esa ciudad."); return@post }
                a.dialogo().setTitle("Elija su ciudad").setItems(r.map { "${it.nombre} — ${it.detalle}" }.toTypedArray()) { _, i ->
                    Clima.guardar(a, r[i]); Registro.anotar(a, "Ajustes", "Ciudad para el clima elegida"); a.refrescar()
                }.show()
            }
        }
    }
}
