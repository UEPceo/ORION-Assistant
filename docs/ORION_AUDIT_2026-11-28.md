# ORION — Auditoría funcional y seguridad (28-11-2026)

Base revisada: rama de estabilización, commit `ec42994f00893762ee520fe45e354355eb3ce606`. Revisión estática de catálogo, contratos, router, dispatcher, permisos, runtime, brain retrieval, manifest y documentación. No sustituye pruebas instrumentadas en el teléfono.

## Auditoría funcional: capacidades reales vs. catálogo

### Funcional / implementado con límites
- **Voz + ASR/TTS + LLM local:** arquitectura y rutas de código presentes. La CI no prueba descarga/inferencia ONNX/llama en el teléfono ni calidad acústica.
- **Conocimiento/RAG:** corpus local, packs, fuentes, fragmentación, ranking, verificación, detección de conflicto y fallback. Las fuentes fallidas se registran como tipo de error; la evidencia se filtra por dominio y HTTPS. Calidad de embeddings y relevancia real aún requieren benchmark en dispositivo.
- **Aprendizaje controlado:** captura por orden explícita, cuarentena/revisión/publicación/rollback; no es entrenamiento neuronal ni aprendizaje automático de conversaciones.
- **Planificación:** propuestas estructuradas, parser, operaciones allowlist, checkpoints y ejecución de conectores con confirmación. No equivale a agente autónomo universal; no hay sandbox general de código ni reparación/ciclo de CI universal.
- **Gmail:** lectura/búsqueda de mensajes y metadatos; scope de lectura. El catálogo del brain menciona `create_draft`, pero el descriptor real del conector no lo anuncia y el provider mostrado no lo ejecuta: tratar borradores como no operativos hasta verificar implementación y tests.
- **GitHub:** lectura y escrituras de ingeniería (rama/commit/PR) bajo confirmación. Operaciones de escritura deben validarse contra rutas, SHA y allowlist; faltan runner general y recuperación iterativa.
- **Maps:** abre intents del sistema; buscar es acotado y navegar provoca acción externa. No significa que ORION tenga acceso a navegación, ubicación continua o API Places.
- **Calendario Android:** lectura con permiso y preparación de evento que el usuario revisa/guarda; no asumir escritura directa ni edición/borrado.
- **Keep / notas:** intercambio mediante Sharesheet; no existe acceso universal a notas privadas de otras apps.
- **PescaIA:** páginas públicas acotadas; no acceso a datos privados ni previsión/mareas dinámicas garantizado.
- **Multimedia:** adaptadores disponibles, pero requieren endpoint/workflow verificados y consentimiento; no es capacidad local lista para usar.
- **Code sandbox / auto-modificación:** no implementados; correctamente marcados como no disponibles.

### Riesgos de discrepancia del catálogo
1. El catálogo `ToolCapabilityCatalog` y los descriptores de conectores son dos fuentes de verdad. Revisar sincronización automática para evitar declarar operaciones (ej. borradores Gmail) que no están registradas/ejecutables.
2. La baseline de capacidades contiene criterios declarados como aprobados. Deben etiquetarse como “evidencia de código/CI” vs. “verificado en dispositivo”; no es una puntuación empírica independiente.
3. Las diagnósticas describen rutas, dependencias y recuperación orientativa; solo deben afirmar una causa cuando el log/runtime aporte evidencia.
4. El éxito de CI no demuestra los modelos nativos, permisos, notificaciones, rendimiento, ni llamadas reales en el teléfono.

## Auditoría de seguridad y privacidad

### Hallazgos a abordar
- **S1 — Cleartext global activado (alto/medio): RESUELTO en el estado actual de `main`.** El Manifest establece `android:usesCleartextTraffic="false"` y `network_security_config.xml` mantiene `cleartextTrafficPermitted="false"` en la configuración base. Solo hay excepciones explícitas para `localhost`, `local`, `127.0.0.1` y `10.0.2.2`, destinadas a servicios locales/desarrollo. Mantener APIs y autenticación remotas en HTTPS; revisar cualquier nuevo host LAN antes de añadirlo.
- **S2 — Permiso amplio de contactos (medio): MITIGADO en el Manifest actual.** `READ_CONTACTS` no aparece declarado en `app/src/main/AndroidManifest.xml`; el flujo de búsqueda de agenda comprueba y solicita el permiso en tiempo de ejecución cuando la función lo necesita. Existe también el selector nativo `ACTION_PICK` sin permiso global. Mantener ambas rutas y no añadir el permiso al Manifest sin justificar el caso de uso.
- **S3 — Confirmación/allowlist (control positivo):** Dispatcher central, Gate por operaciones, conector registrado y estado conectado; confirmación ligada a acción exacta y de un solo uso. Mantener sin bypass.
- **S4 — Secretos (control positivo con límite):** Keystore y redactado documentados; el detector de secretos es heurístico, no garantía. No registrar tokens, contenido privado innecesario o datos de contacto.
- **S5 — Backup y almacenamiento (control positivo):** backup Android deshabilitado y base cifrada documentada; implica que la recuperación/exportación entre dispositivos aún no existe.
- **S6 — Permisos runtime:** micrófono, contactos, telefonía, calendario y notificaciones deben pedirse contextual y separadamente; no solicitarlos al iniciar sin una función activa.
- **S7 — Mensajería:** no permitir que el LLM transforme una mención ambigua en un envío. Destinatario, texto y canal deben ser revisados; ORION no puede afirmar “enviado” cuando solo abrió WhatsApp.

## Prioridad de remediación
1. Resolver CI: el run de calidad falló por dos referencias no declaradas en `VoiceLabUnitTest.kt`; ya corregidas en commit `ec42994`. R8 release/JNI smoke pasó en el run anterior.
2. Ejecutar validación física (Galaxy A17): primera descarga, interrupción/reanudación, ASR, TTS, LLM, llamadas, alarmas/notificaciones, permisos y recuperación.
3. Auditar/eliminar `usesCleartextTraffic=true` global si no es requisito; si hay endpoint LAN HTTP, restringirlo y documentar excepción.
4. Revisar necesidad real de READ_CONTACTS y usar selector Android para contactos puntuales cuando sea posible.
5. Hacer catálogo/descriptores/tests una fuente coherente; marcar capacidades como “verificado en CI”, “verificado en dispositivo”, “configurable” o “no implementado”.

