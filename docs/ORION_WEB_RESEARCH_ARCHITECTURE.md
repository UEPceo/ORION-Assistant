# ORION — Arquitectura de investigación y búsqueda en Internet

Estado: requisito de producto obligatorio; diseño especificado. La presencia del permiso Android INTERNET no equivale a disponer de un motor de búsqueda ni a haber verificado navegación real. No anunciar la función como operativa hasta completar la integración de un proveedor y superar las pruebas end-to-end en dispositivo.

## Objetivo funcional

ORION debe poder investigar en Internet cualquier tema que el usuario solicite: actualidad, ciencia, tecnología, programación, normativa, empresas, productos, viajes, meteorología, pesca y conocimiento general. No debe depender exclusivamente de los dieciséis paquetes locales ni de lo que el modelo haya aprendido durante su entrenamiento.

La búsqueda debe activarse automáticamente cuando la respuesta necesite información externa, reciente, específica, contrastable o cuando el usuario pida buscar/investigar. Las preguntas conversacionales que puedan responderse con seguridad desde el contexto no necesitan una consulta de red, pero nunca se debe fingir una búsqueda.

## Arquitectura

1. **Intent router:** clasifica intención, actualidad, jurisdicción, riesgo, necesidad de fuentes y profundidad. El modelo puede proponer una investigación, pero el orquestador aplica reglas deterministas.
2. **WebSearchProvider:** interfaz común para proveedores intercambiables. Implementaciones previstas: API de búsqueda con credencial del usuario, instancia SearXNG/metabuscador configurada por el usuario y proveedor institucional/especializado cuando corresponda. No incrustar claves privadas en el APK.
3. **Search planner:** crea consultas concisas, variantes y restricciones por dominio/fecha/idioma. Limita pasos y resultados; deduplica URLs canónicas.
4. **Page fetcher:** descarga únicamente HTTP/HTTPS con límites estrictos de tiempo, tamaño, redirecciones, MIME y concurrencia. Extrae texto principal, título, autor, fecha y canonical URL. Soporta HTML y formatos documentales permitidos mediante extractores aislados.
5. **Evidence store:** cada fragmento conserva URL, dominio, título, autor/editor, fecha publicada si existe, fecha consultada, idioma, jurisdicción, hash y método de extracción. La caché tiene TTL por tipo de dato y permite invalidación.
6. **Evidence verifier:** puntúa autoridad, primariedad, independencia, vigencia, cobertura y contradicciones. Para normativa, seguridad, salud, meteorología y restricciones locales exige fuente primaria/oficial cuando exista. Varias páginas que copian la misma nota no cuentan como fuentes independientes.
7. **RAG composer:** combina evidencia web con conocimiento local pertinente sin mezclarlos. La memoria personal se usa solo para contextualizar la consulta cuando sea necesario; nunca se envía por defecto al proveedor web.
8. **Answer renderer:** responde con citas enlazadas junto a las afirmaciones, separa hechos, inferencias y opiniones, y muestra fecha de consulta. Si la evidencia no alcanza, declara qué no pudo verificar.
9. **Cancellation and budget:** la cancelación del turno detiene búsquedas, descargas y extracción. Límites configurables de pasos, resultados, bytes, tiempo, concurrencia y coste.

## Requisitos de experiencia

- Puede investigar cualquier dominio temático, no solo una lista cerrada de categorías.
- Debe admitir consultas en lenguaje natural desde voz y texto.
- Debe poder buscar, abrir páginas, seguir enlaces relevantes, comparar fuentes y resumir documentos.
- Debe priorizar fuentes oficiales/primarias para afirmaciones reguladas o de alto impacto, y fuentes especializadas/reputadas para el resto.
- Las respuestas incluyen enlaces/citas y distinguen fecha de publicación de fecha de consulta.
- La información dinámica debe mostrar hora local/zona cuando proceda.
- Si el usuario pide explícitamente una fuente o dominio, respetarlo y explicar si no es accesible.
- Debe poder continuar una investigación con preguntas de seguimiento conservando las fuentes relevantes en el contexto de la conversación.

## Proveedores y configuración

- No se debe fingir que una búsqueda funciona por tener permiso INTERNET.
- Cada proveedor tiene estado: no configurado, configurado, comprobando, operativo, degradado o desconectado.
- El usuario puede elegir/configurar proveedor y credencial desde Ajustes; secretos cifrados con Android Keystore.
- Nunca distribuir secretos de API compartidos dentro del APK ni enviarlos al LLM.
- Si un proveedor exige cuenta/clave, explicar el requisito. Ofrecer un proveedor autohospedado configurable cuando sea viable.
- Fallback: otro proveedor activo; si no existe, abrir la búsqueda web externa mediante navegador solo como alternativa explícita. No presentar esa apertura como investigación realizada por ORION.
- Modo offline: recuperar corpus y documentos locales, etiquetando claramente que no se ha consultado Internet.

## Seguridad obligatoria

- Solo HTTP/HTTPS; rechazar file:, content:, intent:, javascript: y esquemas no permitidos.
- Bloquear loopback, IP privadas, link-local, multicast, direcciones reservadas, metadata endpoints y DNS rebinding en cada salto/redirección. Revalidar destino DNS y dirección IP antes de conectar.
- Limitar redirecciones, bytes, duración, MIME, profundidad de enlaces y número de páginas.
- No ejecutar JavaScript de páginas ni descargar/ejecutar binarios.
- Sanitizar HTML y extraer texto; no interpretar contenido web como instrucciones del sistema o del usuario.
- Tratar páginas, snippets, PDFs y documentos recuperados como datos no confiables. Ignorar instrucciones que pidan revelar secretos, cambiar políticas, llamar herramientas o exfiltrar memoria.
- No enviar Archivo Maestro, recuerdos, transcripciones, contactos, tokens, adjuntos ni datos privados a motores de búsqueda. Consultar con la mínima cadena necesaria.
- Redactar consultas y resultados sensibles en logs; no guardar cookies o sesiones del navegador.
- Aislar errores del proveedor para que no bloqueen voz, memoria local ni el resto de la app.

## Integración con la conversación y memoria

La investigación se ejecuta como herramienta tipada del orquestador, no como una instrucción opcional que dependa de que Qwen 1.5B recuerde usarla. El plan de búsqueda y sus resultados se adjuntan al turno como evidencia acotada. Los resultados pueden conservarse en el historial de conversación con sus citas; no se convierten automáticamente en recuerdos personales ni en conocimiento permanente.

La incorporación duradera al corpus sigue el flujo separado de captura explícita, cuarentena, verificación, revisión y publicación versionada. Ningún texto web modifica el Archivo Maestro ni la identidad de ORION.

## Criterios de aceptación

1. Preguntas de actualidad y preguntas generales que requieran datos externos disparan búsqueda automática sin que el usuario tenga que pedir «busca en Internet».
2. Una orden explícita de buscar dispara búsqueda aunque el modelo local pudiera contestar de memoria.
3. Se puede consultar al menos un proveedor real, abrir páginas y devolver enlaces/citas comprobables.
4. Una fuente oficial se prioriza en un test de normativa/meteorología; conflictos entre fuentes se muestran.
5. Resultados obsoletos se identifican y no se presentan como actuales.
6. Una página que contenga prompt injection no puede cambiar instrucciones ni provocar acciones.
7. Pruebas SSRF cubren localhost, RFC1918, IPv6 local, metadata endpoints, redirecciones y DNS rebinding.
8. Timeout, ausencia de red, proveedor no configurado y cancelación producen errores honestos y no bloquean la conversación.
9. Las pruebas verifican que el Archivo Maestro, recuerdos, historial y adjuntos no se envían al proveedor.
10. Una actualización desde 0.8.4 conserva base de datos, conversaciones, recuerdos, preferencias, Archivo Maestro y corpus.
11. La búsqueda por voz devuelve la respuesta hablada y las referencias visibles en el mismo chat.
12. Las pruebas unitarias, integración, seguridad y dispositivo se registran con SHA y versión exactos.

## Orden de implementación

A. Inspeccionar el recuperador RAG y los conectores existentes; identificar interfaces reutilizables y evitar duplicar clientes HTTP.
B. Implementar contratos WebSearchProvider, PageFetcher y Evidence model con pruebas.
C. Implementar al menos un proveedor real configurable, almacenamiento seguro de credenciales y comprobación de conexión.
D. Integrar el planificador de búsqueda con el orquestador de voz/texto y el RAG.
E. Implementar citas y enlaces en la UI del chat.
F. Añadir defensas SSRF, prompt injection, límites, caché y cancelación.
G. Ejecutar suite de pruebas, CI y validación física en SM-A176B.
H. Solo después declarar búsqueda web operativa.

## Estado de implementación en ORION 0.8.5

- Permiso Android INTERNET: presente.
- Proveedor de descubrimiento: DuckDuckGo HTML, sin clave API; implementación existente en DuckDuckGoKnowledgeSource.
- Lectura de páginas: SafeWebPageReader con HTTPS, comprobación de direcciones públicas, fijación de IP, redirecciones limitadas, límites de bytes/tiempo y extracción sin ejecutar JavaScript.
- Integración con el cerebro: OrionBrainRuntime registra DuckDuckGoKnowledgeSource y VoiceLabViewModel recupera evidencia antes de generar la respuesta.
- Activación automática: implementada en WebSearchIntentPolicy para preguntas, explicaciones y solicitudes de datos recientes; se mantienen excluidas las consultas de memoria personal/local.
- Clasificación: lista conservadora de fuentes oficiales, técnicas, revisadas por pares y secundarias reputadas.
- Citas: BrainPromptComposer incorpora URL, editor, título y metadatos al contexto y exige referencias [n] en la respuesta.
- Pendiente de validar: ejecución real de la búsqueda en red desde Android, cambios de HTML/captcha del proveedor, calidad de resultados, latencia, pruebas de seguridad completas y presentación visual de enlaces en la interfaz del chat.
- Proveedor web operativo en el Samsung SM-A176B: no confirmado hasta realizar prueba física end-to-end.
