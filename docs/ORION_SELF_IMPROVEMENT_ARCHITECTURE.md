# ORION — arquitectura de automejora supervisada

## Las siete líneas
1. Evaluación del rendimiento por tipo de tarea.
2. Selección adaptativa de complejidad del razonamiento.
3. Detección de degradación y errores recurrentes.
4. Memoria de correcciones y resultados confirmados.
5. Autoevaluación antes/después de cada mejora.
6. Observación y diagnóstico automáticos.
7. Preparación y evaluación automática de propuestas de mejora.

## Circuito integrado
Observaciones agregadas sin contenido conversacional → evaluación por dominio → detección de desviaciones → contraste con feedback explícito y diagnósticos → propuesta verificable → pruebas aisladas → comparación antes/después → revisión humana → integración autorizada → seguimiento de regresiones.

## Componentes existentes y nueva base
- `SelfImprovementEngine` aporta métricas por dominio, umbral mínimo de muestras, detección de degradación y puerta de comparación antes/después.
- `ResponseFeedbackStore` conserva valoraciones explícitas y metadatos de duración con retención limitada; no duplicar ese almacenamiento.
- `DiagnosticFindingExtractor` y `DiagnosticHypothesisAnalyzer` aportan errores registrados y patrones recurrentes. Un patrón repetido es hipótesis, no causa raíz.
- `SupervisedImprovementPlanner` prepara tareas y criterios de aceptación; nunca modifica código.
- `CriticalReasoningPromptComposer` evoluciona en PR #157 hacia selección adaptativa de profundidad.
- La memoria contextual existente mantiene continuidad; las correcciones confirmadas deben distinguirse de inferencias del modelo.

## Límites
- No guardar prompts, transcripciones, documentos, contactos ni texto libre de respuestas en métricas.
- No entrenar ni modificar pesos automáticamente.
- No aplicar cambios de código, permisos, proveedores, configuración crítica o modelos sin aprobación humana.
- No elevar hipótesis a hechos.
- Toda mejora necesita baseline, evaluación, pruebas negativas, comparación de latencia/RAM y reversión.
- CI se vincula al SHA exacto. CI verde no sustituye validación física.
- Los cambios, despliegues o consumo de recursos de Vercel permanecen bloqueados salvo la autorización literal establecida por el usuario.

## Estado
Esta entrega añade los primitivos deterministas de evaluación y puerta de regresión. Las integraciones de observación de turno, persistencia de señales de corrección, UI de revisión y benchmarks automáticos de extremo a extremo siguen pendientes.
