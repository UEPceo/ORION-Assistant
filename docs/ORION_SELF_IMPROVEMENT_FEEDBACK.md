# Feedback explícito y automejora local

## Flujo del usuario
Cada respuesta de ORION en el transcript puede recibir una valoración útil/no útil. El feedback se guarda localmente y una segunda valoración del mismo turno actualiza el registro existente. La UI indica que se ha guardado.

## Atribución
El turno de usuario precedente se clasifica localmente en un dominio grueso (conversación, conocimiento, razonamiento, planificación, código, voz, herramientas, creatividad u otro). Se guarda únicamente la categoría, el ID de turno, la valoración, el timestamp, duración y motivo estructurado opcional. No se guarda la petición ni la respuesta.

## Retención
ResponseFeedbackStore mantiene hasta 100 registros y una ventana de 30 días. El usuario puede borrar los registros mediante la API existente clear(); falta añadir un control de borrado en UI.

## Limitaciones
- Clasificador heurístico: ambiguo y multi-intención, debe validarse con un corpus mayor.
- El rating refleja utilidad percibida; no confirma veracidad.
- El bridge agregado no atribuye causalidad.
- Todavía no se integra un panel de revisión en la UI ni la ejecución de benchmarks contra una baseline de modelo.
- No hay entrenamiento de pesos ni cambios automáticos. Propuestas y cambios requieren revisión humana y CI.

## PRs
- #170: clasificación gruesa y bridge de feedback.
- #172: clasificación causal mejorada.
- #173: benchmark offline.
- #174: almacenamiento y agregados por dominio.
- #175: controles de feedback en el transcript.
