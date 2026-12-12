# JARVIS

Asistente personal en español para Android (POCO X7 Pro, HyperOS 3 / Android 16), con extensión futura al PC.

El proyecto avanza por fases y cada fase necesita aprobación explícita del propietario:

- **Fase 0, investigación y viabilidad:** terminada.
- **Pruebas de concepto en el teléfono:** en curso, bloque 1.

## Contenido actual

- `app/`: **JARVIS Pruebas**, una app de pruebas de concepto. No es el asistente final.
- `docs/PRUEBAS.md`: cómo instalarla y qué hace cada prueba.

## Privacidad

La app de pruebas guarda los resultados solo en el teléfono. El audio se analiza en el dispositivo y no se graba.

Solo hay tres descargas desde Internet, y todas las inicia el usuario:

- El modelo Vosk.
- Gemma 4, desde Hugging Face.
- Gemini Nano, a través de Google.

Este repositorio no contiene ninguna clave ni credencial.

## Licencias de terceros

- **openWakeWord:** el código es Apache 2.0. Los modelos preentrenados (`hey_jarvis`) son CC BY-NC-SA 4.0, solo para uso no comercial. Se descargan al compilar y no se guardan en el repositorio.
- **Vosk:** Apache 2.0.
- **Gemma 4:** Apache 2.0.
- **ONNX Runtime:** MIT.
