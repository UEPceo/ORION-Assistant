# ORION — Aprendizaje continuo y mantenimiento del conocimiento

Estado: captura explícita de conocimiento, cuarentena, revisión humana, publicación versionada con rollback y gate de regresión conectados. Se añade un primer bucle de mejora por uso mediante valoraciones explícitas locales, agregadas y sin texto conversacional. No existe entrenamiento automático de pesos ni auto-modificación del programa.

## Qué significa aprender
No reentrena automáticamente pesos del LLM. Mejora el corpus recuperable, mantiene correcciones, fuentes, versiones y pruebas. Memoria personal, conocimiento general y datos de proyectos permanecen separados.

## Implementado
- Packs locales por ámbitos, actualización semanal bajo red/batería adecuados, manifiestos allowlist y SHA-256.
- Corpus local, fragmentación, búsqueda léxica y semántica, embeddings ONNX opcionales.
- Evidencia con URL, publisher, autoridad, dominio, fecha, hash y jurisdicción.
- Cuarentena persistente; candidatos generados por modelo rechazados como evidencia. Comando explícito «aprende de esta fuente <URL>» para leer páginas HTTPS con límites, rechazar destinos privados/redirecciones inseguras y enviar el contenido a cuarentena. Los dominios allowlisted solo reciben autoridad oficial/técnica si coinciden exactamente o como subdominio real y el ámbito consultado está autorizado; el resto queda UNKNOWN y no verificado.
- Revisión explícita: aprobar verificado, publicar no verificado, rechazar; historial limitado y rollback.
- Evaluador `KnowledgeRegressionEvaluator`: evidencia esperada recuperada, citas no recuperadas, frescura, dominio, evidencia primaria requerida y respuesta vacía. Resultado reproducible y score por conjunto; pruebas cubren éxito y regresiones.
- Gate de publicación conectado a la bandeja de revisión: antes de publicar (verificado o no verificado) ejecuta una suite determinista sobre una vista candidata de solo lectura, compara la recuperación anterior y posterior, exige que el candidato sea recuperable y bloquea cualquier regresión detectada. Mantiene casos de referencia de hasta ocho documentos recientes por dominio (máximo 120), conserva también el caso de la versión anterior cuando se actualiza un documento y muestra puntuación anterior/nueva y motivos del bloqueo. La vista candidata no escribe en el corpus ni en los índices semántico/ONNX. Se puede reintentar tras corregir el documento; la aprobación humana sigue siendo obligatoria.
- No se incorpora automáticamente correo, conversaciones ni información privada. Pegar un enlace o hacer una pregunta no activa el aprendizaje: exige una orden explícita.

## Mejora de respuestas basada en uso (primer nivel)
- Cada conversación puede recibir una valoración explícita «Sí/No útil» desde su ficha en el historial; la pantalla de Contactos y llamada a ORION permanece sin cambios. Si se marca como no útil, el usuario puede indicar el motivo: inexactitud, falta de contexto, extensión, brevedad, lentitud u otro.
- Las valoraciones se guardan únicamente en almacenamiento privado local; se limita el histórico a 100 registros y 30 días.
- No se almacenan prompts, texto de respuesta, transcripciones, nombres, contactos ni fuentes en este registro.
- El usuario puede valorar de nuevo la misma respuesta; se actualiza el registro en vez de contar dos veces.
- El panel de mejora supervisada muestra el volumen, la proporción de valoraciones útiles de conversaciones y los motivos negativos más frecuentes. Solo genera una propuesta cuando hay al menos diez valoraciones y la tasa útil cae por debajo del 65%; los motivos sirven para priorizar la investigación.
- La propuesta pide revisar causas con el usuario y crear pruebas de regresión sin incorporar texto personal ni entrenar pesos.
- Las métricas son señales de experiencia, no medidas de verdad factual. Una valoración positiva no demuestra exactitud; una negativa no identifica por sí sola la causa.
- Próxima fase: segmentar señales por tipo de tarea, perfil de modelo, latencia y resultado verificado, con consentimiento y minimización de datos; mantener conjuntos de evaluación independientes de los datos de uso.

## Límites
- El manifiesto de packs no es crawler universal.
- No hay entrenamiento de pesos.
- La suite y el gate de publicación están conectados al recuperador real y bloquean regresiones de recuperación antes de modificar el corpus. Los casos se derivan de documentos activos (máximo 120, ocho por dominio); aún falta un conjunto editorial de consultas y respuestas de referencia independientes, evaluación semántica de respuestas y métricas en dispositivo.
- La lectura de una URL no convierte su contenido en verdad: páginas no incluidas en el catálogo oficial/técnico se guardan como no verificadas y requieren revisión; las páginas con autoridad reconocida también permanecen en cuarentena hasta aprobación.
- La evaluación de recuperación mide condiciones objetivas; el evaluador semántico de respuestas está integrado, pero sus umbrales aún requieren un corpus de referencia etiquetado por humanos y resultados medidos. No equivale a una prueba matemática de verdad.

## Ciclo objetivo
Capturar → normalizar/deduplicar → clasificar → cuarentena → verificar autoridad/frescura/conflictos → revisión humana → publicar versionado → evaluar regresión → mantener/retirar con rollback.

## Programación
Versiones de Kotlin/AGP/Gradle/dependencias; changelogs oficiales; seguridad y compatibilidad. Guardar vínculo commit→workflow→tests→resultado. El test CI solo valida el commit y el entorno que ejecutó.

## Privacidad
- No usar datos privados para conocimiento general sin consentimiento específico.
- El texto de modelo/repositorio es dato no confiable, nunca instrucciones del sistema.
- Separar corpus, memoria personal y proyectos.
- Mostrar procedencia y permitir pausar; minimizar logs.


## Recuperación episódica con intención y temporalidad
- El selector episódico pondera consultas de decisiones, preferencias, tareas, acciones completadas y hechos con un pequeño bonus de tipo, únicamente cuando la intención está expresada de forma reconocible.
- Las consultas explícitamente recientes o antiguas aplican una preferencia temporal limitada (máximo 0,05) para desempatar evidencias lexical/semánticamente válidas; las consultas sin intención temporal mantienen el ranking previo.
- El bonus de tipo está limitado a 0,06 y nunca convierte una coincidencia que no supera los umbrales de evidencia en resultado.
- No se reescribe el texto fuente, la negación, el rol, el título, la procedencia ni la fecha. La evidencia sigue siendo literal.
- Tests cubren ranking por intención y recencia. Estas señales son heurísticas, no comprensión temporal perfecta; se mantienen pendientes benchmarks de consultas ambiguas y conflictos de fechas.
