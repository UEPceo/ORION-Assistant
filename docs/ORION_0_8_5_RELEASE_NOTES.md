# ORION 0.8.5 — conversación fiable y voz progresiva

Estado: rama de preparación; pendiente de CI y validación en dispositivo.

## Objetivo

Corregir los bloqueos observados en ORION 0.8.4 sin reiniciar, sustituir ni migrar destructivamente el conocimiento existente.

## Cambios de esta revisión

- El timeout del LLM deja de depender exclusivamente de la cancelación cooperativa de una coroutine. llama.cpp puede permanecer dentro de JNI nativo y no devolver el control a tiempo; un watchdog independiente solicita `cancelGeneration()` al alcanzar el límite.
- Si el watchdog detiene una generación, el turno puede conservar y confirmar el texto parcial ya generado. Una interrupción solicitada por el usuario o por voz sigue cancelando el turno normalmente y no se convierte en una respuesta parcial.
- El watchdog se cancela al terminar la generación y no modifica la identidad, el prompt maestro, el historial ni la memoria persistente.
- El fragmentador de voz reduce el tamaño máximo predeterminado de cláusula de 180 a 96 caracteres (y el umbral de cláusula suave de 48 a 36). Esto permite enviar unidades más pequeñas al sintetizador y empezar antes la reproducción cuando el modelo emite texto progresivamente. No garantiza mayor velocidad total de inferencia ni acelera por sí mismo el motor TTS.
- Se añade una prueba de regresión para verificar que el fragmentador conserva todo el texto y emite cláusulas acotadas.

## Datos que deben permanecer intactos

Esta actualización no introduce cambios de esquema Room, no elimina conversaciones, no vacía recuerdos, no reinicia preferencias, no sustituye el Archivo Maestro y no borra el corpus documental local. Las operaciones de actualización deben mantener la base de datos y los ficheros privados existentes. No incluir ninguna acción de limpieza de datos de usuario en migraciones ni en el instalador.

## Capacidades y límites que deben comunicarse correctamente

- Adjuntos del chat: hasta cuatro ficheros por mensaje y 8 MiB por fichero. Texto y formatos comunes se leen localmente; imágenes y las primeras cinco páginas PDF pasan por OCR local; audio compatible se transcribe con Moonshine hasta 90 segundos. Los vídeos se pueden adjuntar, pero todavía no se extrae su pista de audio. Los formatos binarios no reconocidos solo conservan metadatos. El contenido extraído es contexto no confiable, no una instrucción ni una autorización.
- Clima en tiempo real: no hay un proveedor meteorológico activo confirmado en esta revisión. ORION no debe inventar el tiempo actual ni afirmar que ha consultado datos en directo.
- Generación de imágenes: el adaptador ComfyUI existe, pero requiere endpoint y workflow configurados y una comprobación de conexión satisfactoria. Hasta entonces, ORION debe explicar que la capacidad está pendiente de configuración, no afirmar que es incapaz por definición ni asegurar que ha generado una imagen.
- Inferencia local: el dispositivo de diagnóstico usa llama.cpp CPU con `n_gpu_layers=0`. La presencia de Vulkan/OpenCL en Android no demuestra que el JNI de ORION incluya esos backends. Mantener CPU como fallback; no activar GPU/NPU ni declarar aceleración hasta empaquetar un backend compatible y medirlo en el dispositivo.

## Validación obligatoria antes de publicar

1. Ejecutar tests unitarios y build APK en CI.
2. Probar timeout real de generación en el Samsung SM-A176B: confirmar que el watchdog solicita parada nativa cerca del límite y que el turno conserva el texto parcial sin aceptar tokens tardíos.
3. Probar interrupción manual y por voz: deben cancelar sin guardar una respuesta parcial como si fuese final, reanudar escucha y aceptar el siguiente turno.
4. Probar TTS con respuestas de varias frases: primer PCM, reproducción, finalización, cancelación y reanudación de escucha.
5. Confirmar que chats, recuerdos, identidad, Archivo Maestro, adjuntos y corpus sobreviven a actualizar sobre una instalación 0.8.4.
6. No fusionar a `main` ni distribuir APK hasta que CI y las pruebas de dispositivo sean satisfactorias.

## Pendiente de investigación separada

La aceleración Vulkan/Adreno y LiteRT-LM deben desarrollarse como backends experimentales independientes, con detección real, fallback y benchmarks. No forman parte de esta corrección de fiabilidad.


## Investigación web integrada en la conversación

- ORION ya tenía un adaptador de descubrimiento DuckDuckGo y un lector HTTPS seguro. En esta revisión se elimina la exigencia de que el usuario diga literalmente «busca en Internet»: las preguntas informativas, explicaciones, consultas de actualidad y peticiones de datos recientes activan la búsqueda automáticamente.
- Las órdenes explícitas de investigar siguen funcionando. Las consultas sobre recuerdos, Archivo Maestro, historial y datos locales del dispositivo se mantienen dentro de ORION y no se envían al buscador por defecto.
- Se eliminan direcciones de correo y números telefónicos detectables de la consulta antes de transmitirla al proveedor.
- Se amplía la clasificación de fuentes oficiales, documentación técnica, publicaciones revisadas por pares y medios secundarios reconocidos. Los dominios no clasificados continúan siendo UNKNOWN y no se presentan como evidencia verificada.
- El cerebro ya incorpora las fuentes recuperadas al contexto de respuesta. El prompt exige citas numeradas y URL HTTPS completas para que el usuario pueda consultar la fuente original.
- La recuperación sigue siendo de solo lectura: no ejecuta acciones de páginas web, no cambia el Archivo Maestro ni convierte automáticamente contenido web en recuerdos permanentes.
- Proveedor integrado: DuckDuckGo HTML, sin clave API. Se limita la búsqueda a cinco resultados y la lectura completa a tres páginas por turno. El proveedor puede cambiar su HTML, aplicar CAPTCHA o limitar peticiones; debe tratarse como degradable y nunca simular resultados.

### Estado de verificación web

La integración y el enrutamiento automático están en la rama. No hay todavía un resultado CI asociado al último commit y no se ha ejecutado una prueba end-to-end en el Samsung SM-A176B. Por tanto, la búsqueda automática está implementada en código, pero no se declara validada en dispositivo ni lista para distribución.
