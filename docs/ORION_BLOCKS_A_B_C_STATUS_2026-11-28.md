# ORION — Estado de los bloques A, B y C

Fecha de auditoría: 2026-11-28. Alcance: revisión estática del repositorio y de las pruebas existentes. No equivale a validación física en Android.

## A — Cerebro veraz y cobertura de afirmaciones

### Ya existía
- Recuperación local híbrida, fragmentación, metadatos de procedencia, autoridad, dominio, jurisdicción, fechas y hash.
- Verificación de evidencia por dominio, frescura, autoridad primaria y conflictos.
- Evaluador semántico local separado que descompone respuestas en afirmaciones y contrasta cada una con las fuentes recuperadas.
- Auditor determinista que limita citas a IDs recuperados, exige cita válida y confianza mínima, detecta contradicciones y falla de forma conservadora.
- Integración del verificador en el flujo normal de respuestas.

### Añadido en esta fase
- Rechazo de fechas de publicación nulas cuando el dominio exige fecha, fechas no positivas y fechas futuras fuera de tolerancia.
- DraftCoverageGuard: cada afirmación del evaluador debe incluir draftQuote, una subcadena literal de la respuesta original. El guard divide el texto en frases y cláusulas delimitadas por puntuación, saltos de línea y conectores comunes, y exige cobertura factual de cada fragmento sustantivo.
- Si falta cobertura, la respuesta se rechaza antes del auditor semántico.
- El conjunto de afirmaciones extraídas debe conservar números y marcadores semánticos críticos de las citas y cubrir al menos el 65 % de los tokens significativos de cada fragmento; varias afirmaciones atómicas pueden cubrir conjuntamente una frase coordinada, pero una cita extensa con una única afirmación parcial no pasa.
- Las referencias bibliográficas [n] no se confunden con cantidades factuales. Los offsets de citas inválidos fallan de forma cerrada sin provocar excepciones.
- Pruebas adversariales para omisión de frases/cláusulas, citas extensas con afirmación parcial, referencias [n], offsets inválidos y preservación de calificadores.

### Límites pendientes
- La segmentación lingüística y el umbral de solapamiento son heurísticos conservadores: pueden rechazar paráfrasis legítimas y no garantizan cobertura perfecta de construcciones complejas, tablas o listas densas.
- La cita literal acredita localización textual, no que la afirmación sea verdadera; el umbral de tokens solo reduce omisiones, no demuestra equivalencia semántica.
- Sigue haciendo falta un corpus de respuestas etiquetadas por humanos para medir precisión, recall de afirmaciones, falsos positivos y falsos negativos.
- Los comandos y efectos externos deben validarse por el resultado real de la operación; no se deben convertir en afirmaciones de conocimiento.

## B — Agente operativo

### Ya existía
- Contratos tipados de plan, validación de DAG, dependencias, límites de pasos, reintentos y duración.
- Parser estricto de propuestas JSON. La generación automática actual está limitada deliberadamente a consultas externas de solo lectura y tareas locales acotadas.
- Persistencia Room de planes, resultados y checkpoints.
- Recuperación tras cierre del proceso: un paso RUNNING se marca como resultado incierto y nunca se repite automáticamente.
- Reanudación explícita, reintento selectivo, comprobación de dependencias y confirmación contextual por paso.
- Ejecutor conectado al dispatcher de conectores y al manejador local de tareas/notas/recordatorios.
- Ingeniería de repositorios GitHub: rama de trabajo, lectura de archivos seleccionados, propuesta tipada, validación, revisión del diff, digest exacto, aprobación de un solo uso, commit y PR draft.

### Límites reales
- No es un agente universal: el parser de planes no habilita libremente escrituras, compras, llamadas o borrados.
- No existe sandbox general de ejecución/compilación dentro de Android. La validación de código depende de CI externo.
- No todos los conectores tienen capacidades de escritura; no se debe deducir una operación del catálogo si el provider no la implementa.
- Los planes interrumpidos necesitan revisión humana; no hay reejecución automática de efectos externos.

### Añadido en esta fase
- GitHub vuelve a leer la rama tras crearla y el HEAD tras actualizarla; comprueba el SHA esperado.
- Tras crear un PR, vuelve a leerlo y verifica número, título, estado, rama origen/destino y condición draft.
- Si la escritura pudo completarse pero no hay lectura posterior verificable, el conector devuelve un estado no reintentable y pide comprobar el repositorio antes de repetir.
- Los catálogos se alinean con operaciones reales: Gmail solo lectura, Calendario distingue preparación UI de escritura del planificador y GitHub no anuncia COMMENT.

### Decisión
No duplicar motor de planes, persistencia, checkpoints, conectores ni ingeniería GitHub. Ampliar las postcondiciones específicas a otros proveedores solo después de comprobar qué operaciones soportan y cómo se leen de vuelta.

## C — Automejora supervisada

### Ya existía
- Registro de autodiagnóstico versionado con estado vivo de modelos, RAM, almacenamiento, permisos, logs y firmas heurísticas explícitamente etiquetadas como no confirmadas.
- Baseline de capacidades por siete áreas, criterios ponderados, brechas y puntuación.
- Aprendizaje de conocimiento con cuarentena, aprobación humana, versionado, rollback y gate de regresión de recuperación. Esto mejora el corpus, no el código ni los pesos.
- Ingeniería GitHub con diff revisable y aprobación humana para aplicar cambios.

### Añadido en esta fase
- El baseline expone IDs estables de criterios pendientes.
- SupervisedImprovementPlanner transforma brechas declaradas y hallazgos diagnósticos tipados en propuestas con prioridad, evidencia, tarea sugerida y criterios de aceptación.
- Las señales heurísticas se rebajan a prioridad LOW y solo proponen recopilar evidencia; los eventos confirmados por log proponen reproducir y diagnosticar.
- Ajustes incluye una sección de propuestas y permite copiar la tarea para abrir una sesión de ingeniería supervisada.
- Los diagnósticos estructurados recientes se leen fuera del hilo principal y se incorporan al planner. Solo se aceptan eventos ERROR con ID OR- registrado; se deduplican, limitan y redactan credenciales comunes.
- La clasificación distingue ASR y TTS incluso cuando el componente incluye ambos términos; el evento confirma el registro, nunca la causa raíz.

### Límites pendientes
- Las propuestas se generan desde el baseline y eventos ERROR estructurados recientes; no se consideran todas las líneas de log ni señales heurísticas como fallos confirmados.
- No existe aún un registro persistente de propuestas, aprobaciones, commit, CI, puntuación anterior/posterior y resultado final.
- No se realizan cambios automáticos. La implementación sigue pasando por la sesión de ingeniería, revisión del diff, aprobación explícita y PR.
- Falta comparar automáticamente el estado anterior y posterior con el mismo conjunto de pruebas y enlazarlo al commit exacto.

## Reglas de avance
1. Auditar antes de añadir: reutilizar componentes existentes.
2. Una propuesta no es un cambio aplicado.
3. Una aprobación de diff no equivale a CI verde.
4. Un CI verde no equivale a validación física.
5. Una señal heurística no es una causa raíz.
6. No declarar aprendizaje de pesos: el aprendizaje actual es de conocimiento recuperable y memoria controlada.