# JARVIS Pruebas: bloque 1

## Instalar

1. En el teléfono, abre la página **Releases** del repositorio y descarga el último `jarvis-pruebas-N.apk`.
2. Ábrelo. Android pedirá permitir **instalar apps desconocidas** al navegador: acéptalo solo para esto. Después puedes desactivarlo.
3. Play Protect o HyperOS pueden avisar de que la app no está verificada. Es normal en una app propia. El código está en este repositorio.

## Orden de las pruebas

Están ordenadas de menor a mayor riesgo.

| Orden | Prueba | Qué comprueba | Duración aproximada |
| --- | --- | --- | --- |
| 1 | 9, alarmas | Si el reloj de Xiaomi acepta alarmas y temporizadores sin abrir su pantalla | 6 min |
| 2 | 2, asistente | Si HyperOS deja elegir a JARVIS como asistente y si se abre bloqueado | 5 min |
| 3 | 4, voz a texto offline | Si el teléfono entiende español sin Internet | 15 min |
| 4 | 3, palabra clave | Aciertos con «Hey Jarvis» y falsas alarmas con la TV | 10 min + 60 min |
| 5 | 1, escucha con pantalla apagada | Si HyperOS mantiene viva la escucha y cuánta batería gasta | 2 h o una noche |
| 6 | 6, IA en el teléfono | Gemini Nano y Gemma 4: velocidad y calidad en español | 30 min + descarga |

Al terminar, ve a la pantalla principal y pulsa **Compartir todos los resultados**. Envía el texto por el chat del proyecto.

## Deshacer todo

- Desinstala **JARVIS Pruebas**. Se borran los resultados y los modelos descargados.
- Si la elegiste como asistente, vuelve a elegir Google en Ajustes > Apps > Apps predeterminadas > Asistente digital.
- Borra la alarma «Prueba JARVIS» de la app Reloj.
