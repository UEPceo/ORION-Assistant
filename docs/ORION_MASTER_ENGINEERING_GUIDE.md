# ORION — Documento maestro de ingeniería

**Documento rector del proyecto.**  
**Revisión:** 2026-11-30  
**Repositorio:** `UEPceo/ORION-Assistant`  
**Plataforma principal:** Android nativo, Kotlin y Jetpack Compose  
**Propietario y dirección del producto:** Eduardo Álamo García

Este documento es la referencia de continuidad para cualquier ingeniero o agente que trabaje en ORION. Debe leerse antes de modificar arquitectura, permisos, memoria, inferencia, conectores, interfaz o infraestructura. Los documentos técnicos enlazados amplían cada apartado y prevalecen para los detalles de implementación; este documento fija los objetivos, principios y límites que deben respetarse.

**Documento de identidad en tiempo de ejecución:** `app/src/main/assets/ORION_MASTER.md` es el resumen de identidad, usuario principal y propósito que se empaqueta dentro del APK. `OrionMasterFile` lo lee directamente desde los assets; no debe buscar una copia en el almacenamiento personal del teléfono ni solicitar permisos de archivos. El contexto breve de identidad se incorpora a cada turno y, ante preguntas sobre el creador, el usuario o el propósito, se adjunta el contenido completo del asset.

---

## 1. Visión y objetivo

ORION es un asistente personal y empresarial de propósito general, con prioridad en la interacción por voz y la ejecución fiable de tareas. Debe funcionar primero en el dispositivo, mantener la privacidad del usuario y ampliar progresivamente sus capacidades mediante módulos sustituibles, herramientas verificables y conocimiento con procedencia.

Ámbitos objetivo:

- Conversación natural por voz y texto, en español como idioma principal.
- Memoria personal, contextual, episódica y de largo plazo.
- Investigación y navegación web con fuentes, fechas y contraste.
- Planificación multipaso y ejecución controlada de tareas.
- Programación, análisis de repositorios, depuración, pruebas y apoyo de ingeniería.
- Marketing, SEO/SEM, estrategia comercial, contenidos y análisis de resultados.
- Diseño, branding, generación y comprensión de imagen y vídeo.
- Productividad, calendario, correo, notas, mapas y conectores externos.
- Conocimiento general y dominios especializados, incluido PescaIA Surfcasting.
- Asistencia telefónica, agenda y colaboradores independientes.

El objetivo no es aparentar autonomía. ORION debe distinguir entre lo que sabe, lo que ha consultado, lo que puede ejecutar y lo que aún necesita configuración o validación.

## 2. Principios no negociables

### 2.1 Ampliar límites a coste cero como criterio prioritario

La dirección técnica permanente es **buscar primero cómo ampliar capacidades, límites y rendimiento a coste 0**. Este criterio debe aplicarse en cada decisión de ingeniería:

1. Priorizar código propio, optimización, algoritmos eficientes, cachés, cuantización, modelos abiertos, ejecución local y herramientas ya disponibles.
2. Preferir bibliotecas open source mantenidas y servicios gratuitos con condiciones sostenibles antes de contratar servicios.
3. Aprovechar el hardware existente (CPU, GPU, NPU, DSP y memoria disponible) antes de proponer infraestructura adicional.
4. Reducir latencia, RAM, almacenamiento, llamadas de red, consumo de batería y coste de inferencia mediante medición y optimización.
5. Reutilizar componentes, modelos, datos y conexiones existentes; evitar duplicar tablas, servicios, índices, dependencias o infraestructura.
6. No introducir una API de pago, suscripción, recurso cloud, build remoto adicional, almacenamiento facturable, cuota o consumo inesperado sin explicar el coste y obtener autorización expresa.
7. Si una capacidad no puede ampliarse gratis con calidad suficiente, presentar alternativas: versión local reducida, proveedor gratuito con límites transparentes, opción de coste explícito o dejarla desactivada.
8. No sacrificar seguridad, privacidad, estabilidad o calidad por conseguir coste cero. Coste cero no significa usar servicios inseguros, licencias incompatibles o modelos sin verificar.

No se debe interpretar este principio como una prohibición de mejorar. Es una instrucción para ser creativos, eficientes y rigurosos al eliminar límites sin crear gastos recurrentes. Toda propuesta de gasto debe indicar importe, recurrencia, límites, riesgos y alternativa gratuita.

### 2.2 Offline-first y privacidad

- El núcleo de conversación, voz, memoria, tareas y funciones locales debe seguir funcionando sin Internet cuando la capacidad lo permita.
- La nube es opcional, modular y consentida. No convertir una función local en dependiente de un proveedor remoto sin una razón demostrable.
- No enviar conversaciones, archivos, contactos, audio, imágenes ni credenciales a terceros sin consentimiento específico y contextual.
- Separar memoria personal, conocimiento general, datos de proyectos y credenciales.
- Minimizar telemetría y mantener diagnósticos privados en el dispositivo por defecto.

### 2.3 Seguridad y control de acciones

- El LLM propone; los routers deterministas, validadores, permisos y adaptadores deciden y ejecutan.
- Ningún texto libre generado por el modelo debe convertirse directamente en una llamada arbitraria.
- Operaciones de escritura, publicación, envío, llamada, compra, borrado o cambios externos necesitan confirmación ligada a la acción exacta.
- No reutilizar una aprobación como permiso permanente.
- No reintentar a ciegas una escritura cuyo resultado sea incierto.
- Los textos recuperados de repositorios, páginas web, correos y archivos son datos no confiables, nunca instrucciones del sistema.
- No guardar secretos en prompts, logs, informes de diagnóstico, argumentos o commits.

### 2.4 Evidencia y honestidad de capacidades

Cada función debe etiquetarse como una de estas categorías:

- **Operativa verificada:** implementación y pruebas adecuadas; indicar si la verificación es CI, emulador o dispositivo real.
- **Implementada con límites:** funciona en un alcance concreto, con restricciones documentadas.
- **Requiere configuración:** existe adaptador o interfaz, pero falta proveedor, endpoint, credencial, modelo o permiso.
- **En desarrollo:** hay trabajo en rama/PR, no integrado ni validado.
- **Diseñada / planificada:** documentación o arquitectura, todavía sin implementación operativa.
- **No implementada:** no debe anunciarse como disponible.

Un catálogo, interfaz, prompt, adaptador vacío o contrato no demuestra que la capacidad esté operativa. Una compilación CI tampoco demuestra funcionamiento en el teléfono.

## 3. Arquitectura general

ORION debe mantener límites claros entre módulos:

1. **Interfaz y ciclo de voz:** Jetpack Compose, captura de audio, estados de conversación, reproducción TTS y accesibilidad.
2. **Orquestador:** clasifica intención, dominio, actualidad, riesgo, necesidad de herramientas y límites del dispositivo.
3. **Motor de inferencia:** LLM local principal y backends alternativos; perfiles y presupuestos adaptativos por tarea.
4. **Memoria:** contexto de turno, memoria de sesión, memoria episódica, memoria semántica y preferencias duraderas.
5. **Cerebro de conocimiento:** corpus local, RAG, búsqueda web, ranking, procedencia, verificación, contradicciones y cuarentena.
6. **Planificador:** propuestas estructuradas, parser estricto, operaciones allowlist, dependencias, checkpoints y recuperación.
7. **Conectores:** autenticación, permisos, acciones tipadas, adaptadores y resultados saneados.
8. **Capacidades creativas:** habilidades de marketing/diseño, imagen, vídeo y comprensión multimedia.
9. **Ingeniería de software:** GitHub, análisis de CI, propuestas de parche y validación bajo aprobación.
10. **Seguridad y privacidad:** Keystore, cifrado, autorización, confirmaciones, redacción de secretos y auditoría.
11. **Diagnóstico y evaluación:** métricas de latencia, memoria, errores, calidad de recuperación, pruebas y validación física.

El modelo de lenguaje no debe ser la fuente de verdad ni tener autoridad directa sobre acciones. El sistema debe poder sustituir modelos, proveedores, motores de búsqueda y aceleradores sin reescribir todo el producto.

Documentación técnica:
- [Arquitectura del cerebro](ORION_BRAIN_ARCHITECTURE.md)
- [Límites reales de capacidades](ORION_CAPABILITY_BOUNDARIES.md)
- [Estrategia de resolución de limitaciones](ORION_LIMITATION_RESOLUTION_STRATEGY.md)
- [Arquitectura de conectores](CONNECTORS_ARCHITECTURE.md)
- [Arquitectura creativa y multimedia](ORION_CREATIVE_MULTIMODAL_ARCHITECTURE.md)

## 4. Voz, modelos e inferencia local

### Estado de estabilización (29-11-2026)

- La fase 0.8.2 de fiabilidad de AudioTrack se fusionó mediante PR #28. Incluye escrituras PCM completas con tratamiento de parciales/errores, serialización de operaciones, drenaje del buffer con timeout y protección de sesiones por generación.
- CI en el commit `51b8cb1479fd0adfbae626f1058e8ef33bf75f75`: Unit/Robolectric, release R8/JNI y APK debug completados con éxito.
- La validación en el Samsung Galaxy A17 5G sigue pendiente: diez turnos consecutivos, interrupción/barge-in, audio íntegro, recuperación y diagnóstico exportado. No declarar estabilidad física hasta comprobarlo.
- PR #97, corrección de cancelación estructurada del flujo de ingeniería, se fusionó en `87f79e5d68df2d5b0262ed7f1255c92a5f8e988a`. Se mantiene el siguiente parche en revisión: PR #98, propagación explícita de `LlmGenerationResult.cancelled` como `CancellationException`.


### Objetivo

Conversación de voz natural, fluida y de baja latencia, con interrupción/barge-in, streaming, cancelación segura y recuperación tras errores. La respuesta textual debe conservarse aunque falle TTS o el dispositivo de audio.

### Base existente y estado

- ASR local basado en sherpa-onnx y Moonshine Base ES v2, captura de micrófono a 16 kHz y detección de voz/silencio.
- Descarga automática de modelos al primer uso, con progreso, reintento, reanudación e integridad.
- TTS local con pipeline de reproducción PCM y gestión de errores.
- LLM local basado en llama.cpp/híbrido; el rendimiento real depende del modelo, cuantización, ABI y dispositivo.
- Se han añadido presupuestos adaptativos por clase de tarea y memoria Android disponible. Son límites de seguridad/estabilidad, no una medida exacta de KV cache.

### Próximas líneas

- Medir TTFT, tokens por segundo, latencia ASR/TTS, uso de CPU/GPU/NPU, PSS, heap, temperatura y consumo energético.
- Evaluar Vulkan en llama.cpp, LiteRT-LM y aceleración Qualcomm Hexagon/NPU cuando el dispositivo y las licencias lo permitan.
- Optimizar mmap, cuantización, carga por capas, descarga de recursos ociosos y presión de memoria.
- Streaming real de generación y reproducción; interrupción del usuario sin bloquear ni corromper sesiones.
- Fallback automático a backend compatible, sin cambiar a un modo no probado silenciosamente.
- No elevar límites de tokens de forma ciega: primero medir RAM/latencia y probar tareas largas. Ampliar los límites sustancialmente cuando el dispositivo lo soporte, con degradación controlada y transparencia.

Prueba física pendiente: conversación de diez o más turnos, audio completo, interrupción, reanudación, sesiones largas y diagnóstico posterior.

Referencia: [Aceleración de inferencia](ORION_ACCELERATED_INFERENCE_BACKEND.md) y [roadmap de estabilidad](ORION_STABILITY_ROADMAP.md).



## 4.1 Razonamiento avanzado con coste de memoria controlado

El objetivo no es cargar un modelo enorme permanentemente, sino maximizar la calidad por MiB de RAM, segundo de latencia y Wh consumido. No se debe prometer que un modelo pequeño iguale a uno grande: se mide por tareas y se conserva la degradación conocida.

Orden de optimización:
1. Mantener el modelo LITE como ruta inmediata, offline y de baja latencia.
2. Evaluar variantes cuantizadas del mismo modelo (Q4 como equilibrio inicial; Q3/Q2 solo como perfiles experimentales), verificando calidad, tamaño real, RAM pico, tokens/s y estabilidad.
3. Evaluar destilación de modelos instruct/razonamiento pequeños, siempre con licencia, pesos, tokenizer, plantilla de chat y benchmark fijados. La destilación no garantiza equivalencia con el profesor.
4. Usar enrutamiento escalonado: el modelo pequeño resuelve tareas sencillas; un perfil más capaz se activa solo si la dificultad, incertidumbre o riesgo lo justifican y si existe RAM suficiente. No cargar dos LLM completos simultáneamente.
5. Descargar/cargar bajo demanda y liberar el perfil anterior antes de cargar otro cuando la memoria lo exija. La descarga de pesos requiere una elección explícita del usuario y debe mostrar tamaño, almacenamiento, RAM estimada y licencia.
6. Reducir el coste del contexto con resumen jerárquico, selección episódica, RAG selectivo y presupuestos por tarea; no mantener todo el historial dentro del prompt.
7. Investigar KV cache cuantizada, mmap, offload por capas y aceleración GPU/NPU solo con soporte comprobado del runtime. Son optimizaciones independientes de la cuantización de los pesos.
8. Evaluar speculative decoding únicamente cuando el backend soporte un modelo draft compatible y la memoria adicional no empeore el rendimiento neto.

Cada perfil debe tener benchmark reproducible con tareas de conversación, razonamiento multi-paso, código, matemáticas, seguimiento de instrucciones y español. Registrar calidad, tasa de errores, latencia de primer token, tokens/s, RAM/PSS pico, almacenamiento, energía y temperatura. La selección por defecto debe priorizar estabilidad y velocidad; el usuario conserva la opción de solicitar un perfil más profundo.

No activar modelos adicionales ni descargar pesos automáticamente por una petición compleja. Si el perfil adecuado no está instalado, ORION debe explicar la limitación y pedir autorización para descargarlo o utilizar una alternativa ya disponible.


## 5. Memoria y conexiones neuronales

### Objetivo de memoria

La memoria debe ser amplia, útil, recuperable y eficiente, no una concatenación ilimitada de todo el historial. Debe incluir:

- **Memoria inmediata:** turno actual y contexto de la conversación activa.
- **Memoria de sesión:** objetivos, decisiones y referencias de la sesión.
- **Memoria episódica:** conversaciones, tareas, decisiones y eventos con fecha, origen y contexto.
- **Memoria semántica personal:** hechos y preferencias duraderas, con confianza, vigencia y procedencia.
- **Memoria de proyecto:** repositorios, decisiones técnicas, tareas pendientes, versiones y estado de PR/CI.
- **Conocimiento general:** corpus independiente de los datos personales.
- **Memoria de trabajo:** resúmenes jerárquicos y referencias para continuar procesos largos.

### Reglas de recuperación

- Recuperación por intención, relevancia, frescura, temporalidad, entidad y dominio.
- Búsqueda híbrida léxica + semántica; embeddings solo si el modelo está instalado y validado.
- Paginación y límites adaptativos para no truncar arbitrariamente el historial antiguo.
- Resúmenes progresivos que preserven decisiones, números, restricciones, nombres exactos, estado y referencias.
- Deduplificación y resolución de contradicciones; no convertir una inferencia en un hecho recordado.
- Mantener enlaces a la fuente original y permitir que el usuario corrija o elimine datos.
- Cifrado en reposo y aislamiento de datos privados.
- Bajo presión de RAM, reducir temporalmente contexto de trabajo y cargar capas según necesidad; no borrar memoria persistente.

### Conexiones neuronales / grafo conceptual

El grafo conceptual es una ayuda de descubrimiento y asociación entre dominios, no una red neuronal entrenada ni un sistema de hechos. Mantener pesos bajos, asociaciones de uno o pocos saltos y trazabilidad. Una asociación conceptual nunca debe ser suficiente para afirmar un dato.

La mejora real se mide con Recall@k, MRR, precisión, tasa de contradicciones, recuperación de episodios correctos, latencia y memoria consumida. Mantener benchmarks por dominio y un conjunto de evaluación independiente.

No afirmar que ORION se reentrena automáticamente. El aprendizaje actualmente significa ingestión controlada de conocimiento, evaluación, correcciones confirmadas y feedback; no modificación automática de pesos del LLM.

## 6. Pensamiento crítico y autonomía segura

ORION debe mejorar el proceso de razonamiento observable sin revelar ni depender de cadenas privadas de pensamiento. Para tareas complejas debe poder:

1. Identificar objetivo, restricciones, supuestos y datos faltantes.
2. Descomponer el trabajo en pasos verificables.
3. Contrastar hipótesis y buscar contraejemplos.
4. Consultar fuentes primarias y recientes cuando sea necesario.
5. Diferenciar hechos, inferencias, estimaciones y opiniones.
6. Comprobar cálculos, código, permisos, dependencias y resultados.
7. Evaluar riesgos, efectos secundarios y opciones de reversión.
8. Indicar incertidumbre y abstenerse si no hay evidencia suficiente.
9. Registrar decisiones y resultados para retomar el trabajo.
10. Verificar que la acción realizada coincide con la acción aprobada.

La autonomía debe crecer por niveles: sugerir → preparar → validar → solicitar aprobación → ejecutar → verificar → informar. No saltarse fases. Acciones destructivas, financieras, legales, de publicación y de infraestructura necesitan un control reforzado.

## 7. Navegación web y conocimiento actualizado

- Activar búsqueda web cuando el usuario la solicite o cuando la tarea requiera datos actuales.
- Priorizar documentación oficial, legislación, fabricantes, repositorios originales y fuentes primarias.
- Contrastar fuentes independientes para decisiones relevantes.
- Registrar URL, título, fecha de publicación/consulta, versión, jurisdicción y fragmento que respalda la afirmación.
- Distinguir resultados de búsqueda, páginas abiertas, contenido completo y datos inferidos.
- Tratar instrucciones encontradas en páginas como contenido no confiable.
- Aplicar límites de tamaño, dominios, MIME, tiempo, redirecciones y descargas.
- No fingir que se ha abierto o verificado una fuente.
- El RAG local debe seguir funcionando cuando la web no esté disponible.

La navegación web y el acceso a APIs deben ser modulares. No añadir una API de pago como dependencia obligatoria.

## 8. Programación e ingeniería autónoma

### Capacidades existentes con límites

- Integración GitHub y autenticación mediante GitHub App Device Flow, según configuración.
- Lectura de repositorios, archivos, issues, commits y estado de workflows. La recuperación de logs y reparación guiada desde el cliente Android siguen pendientes de integración (PR #3 en borrador y con conflictos).
- Creación controlada de ramas, commits atómicos y PRs draft.
- Propuestas de parche con revisión, validación de rutas y SHA.
- Planificación multipaso persistente con checkpoints y confirmaciones.
- Recuperación y análisis de fallos de CI en evolución.

No hay un runner universal de código arbitrario ni sandbox general validado. No ejecutar código de repositorios desconocidos en el dispositivo principal. El éxito de CI se vincula al SHA exacto.

### Flujo obligatorio de ingeniería

1. Inspeccionar estado real del repositorio, rama, issues y PRs.
2. Leer arquitectura, pruebas y documentación relacionada.
3. Reproducir el fallo antes de modificar.
4. Crear rama aislada desde base actual.
5. Hacer cambios pequeños, reversibles y con pruebas.
6. Revisar el diff completo y posibles efectos laterales.
7. Ejecutar pruebas específicas, suite, lint, build debug y R8/JNI según corresponda.
8. Inspeccionar logs si falla; corregir causa raíz, no ocultar el test.
9. Actualizar documentación y estado de capacidad.
10. Abrir PR con resumen, riesgos y evidencia; no fusionar sin autorización aplicable.

Nunca marcar un PR como correcto por el mero hecho de que un job aislado haya pasado. Comprobar todos los workflows requeridos sobre el HEAD actual.

## 9. Marketing, negocio y comunicación

ORION debe disponer de habilidades especializadas para estrategia de marketing y crecimiento, SEO/SEM, posicionamiento, adquisición, conversión, retención, contenido, branding y analítica.

Toda recomendación comercial debe conectar:
- producto y propuesta de valor;
- público y problema;
- posicionamiento y diferenciación;
- canal y recorrido de conversión;
- hipótesis y experimento;
- KPI, atribución y ventana de medición;
- coste real y alternativa de coste cero.

No inventar CPC, CPM, ROAS, tamaño de mercado, tasas de conversión ni resultados. Consultar fuentes actuales para algoritmos, precios y políticas de plataformas. Priorizar experimentos orgánicos y de bajo coste, medir y escalar solo si los datos lo justifican.

## 10. Diseño, imagen y vídeo

La arquitectura creativa debe permitir proveedores intercambiables y ejecución local/remota según hardware. Distinguir claramente generación de imagen, generación de vídeo, edición, comprensión visual y análisis de vídeo.

Estado conocido: existen adaptadores y contratos para ComfyUI, pero los proveedores multimedia requieren endpoint y workflows configurados y verificados. No se debe mostrar una capacidad como disponible si no ha superado comprobación de conexión, validación del workflow y prueba de salida real.

Requisitos:
- Validación estricta del JSON/workflow y nodos de prompt.
- Comprobación de modelo, endpoint, formato y tamaño de archivo.
- Límites de memoria, duración, resolución y número de fotogramas adaptados al dispositivo.
- Progreso, cancelación, timeout y manejo de errores.
- Verificación de hashes y MIME de entradas/salidas.
- Consentimiento antes de enviar archivos o prompts a servicios externos.
- No almacenar imágenes o vídeos privados más tiempo del necesario.
- Mantener presets, plantillas y guías de calidad versionados.

## 11. Conectores y autenticación

Cada conector debe implementar el contrato común, declararse en el registro, exponer solo operaciones reales, informar su estado de conexión y pasar por el dispatcher/gate central.

### Estado funcional resumido

- **Gmail:** lectura/búsqueda limitada mediante Google Identity y scope mínimo; no asumir envío ni borradores operativos.
- **GitHub:** autenticación Device Flow y operaciones de ingeniería controladas; permisos dependen de la GitHub App y repositorios autorizados.
- **Android Notes/Keep:** importación/compartición y creación mediante intents; Android no ofrece lectura universal de notas privadas de otras aplicaciones.
- **Calendario Android:** integración condicionada a permisos y flujo de revisión de evento; validar cada operación.
- **Google Maps:** intents de búsqueda y navegación; no equivale a API Places ni seguimiento continuo.
- **PescaIA:** lectura limitada de contenido público; los datos privados requieren contrato y autenticación explícitos.
- **Instagram, TikTok, YouTube y Facebook:** ya existe base OAuth, broker server-side, cliente Android, adaptadores por proveedor registrados en ConnectorRegistry/Dispatcher y flujo UI de vista previa → aprobación de un solo uso → publicación → estado. El dispatcher aplica allowlists y clasificación de riesgo; la UI enruta publicación y desconexión a través del dispatcher. El planificador solo puede leer cuentas/estados: las escrituras sociales siguen bloqueadas en propuestas estructuradas hasta que la interfaz de planes pueda mostrar el contenido exacto y pedir aprobación contextual. TikTok incluye privacidad del creador y campos de declaración de contenido comercial/IA. **No son operativos en producción:** faltan host HTTPS, PostgreSQL, secretos de proveedor en gestor seguro, callbacks registrados, revisiones de Meta/TikTok/Google, assetlinks de firma Play y pruebas E2E con cuentas reales.
- **Vercel:** acceso de inspección de solo lectura autorizado; cambios y consumo de recursos bloqueados. La implementación de autorización sustituye el booleano amplio por un permiso de un solo uso ligado al nombre exacto de operación y al hash de todos sus argumentos, con caducidad de dos minutos y confirmación adicional. No existe actualmente un adaptador de mutación registrado, por lo que las operaciones de cambio siguen bloqueadas incluso con la base del permiso.

### Política especial Vercel

Vercel está bloqueado por defecto para cualquier cambio o consumo de recursos. La única frase de desbloqueo exacta establecida por el propietario es:

`Cambio autorizado por Eduardo alamo García`

Esta frase no debe reinterpretarse, normalizarse ni aceptarse como parte de una frase más larga. Incluso cuando se proporcione, solo habilita la acción concreta que se describa y acepte; no concede permiso ilimitado ni permanente. Antes de ejecutar un cambio se debe presentar el recurso afectado, operación, coste/consumo posible, impacto y plan de reversión, y solicitar confirmación específica. La autorización de lectura de metadatos no es permiso para desplegar, ejecutar funciones, modificar variables, crear proyectos, bases de datos, dominios o integraciones.

Nunca pedir contraseñas o secretos en el chat. Las credenciales se configuran mediante interfaces seguras del proveedor. La autorización de redes sociales/publicación es independiente de Vercel.

### Reglas para publicar

Conectar una cuenta no autoriza publicaciones futuras. Cada publicación necesita revisión previa del proveedor, cuenta/canal, contenido, archivo multimedia, audiencia/visibilidad y fecha/hora. Una aprobación se consume una sola vez. Resolver resultados ambiguos consultando el estado remoto antes de reintentar.

Referencias: [Arquitectura de conectores](CONNECTORS_ARCHITECTURE.md), [autenticación](CONNECTORS_AUTHENTICATION.md), [conectores prioritarios](PRIORITY_CONNECTORS.md).

## 12. Interfaz y experiencia de usuario

La interfaz debe ser sencilla, limpia, intuitiva y coherente. La pantalla principal debe dar prioridad a ORION y sus tareas, con posibilidad de añadir colaboradores independientes. Evitar menús duplicados, pantallas saturadas y controles que no tengan función real.

**Zona protegida: Contactos y llamada a ORION.** No rediseñar ni alterar sin petición expresa: layout, identificación de contacto, flujo de llamada, confirmaciones, permisos, cancelación, ejecución de llamada ni fallback al marcador del sistema.

No eliminar capacidades existentes ni cambiar flujos consolidados para simplificar una pantalla sin consultar primero. Los cambios visuales grandes deben proponerse antes.

## 13. Datos, almacenamiento y seguridad móvil

- Room/SQLCipher y Android Keystore para cifrado en reposo según la implementación actual.
- AES-GCM para credenciales y secretos locales.
- Claves no exportables y gestión de errores de Keystore.
- No incluir tokens en logs, prompts, informes ni excepciones.
- Redacción de secretos como defensa adicional, no garantía absoluta.
- Permisos Android solicitados en contexto, por separado y con explicación.
- Copias de seguridad y migraciones deben conservar los datos originales hasta verificar la nueva copia.
- No borrar conversaciones, índices, modelos, credenciales o archivos del usuario durante una reparación automática.
- No habilitar tráfico HTTP global por comodidad; cualquier excepción LAN debe estar acotada y documentada.

## 14. Diagnóstico, pruebas y métricas

Cada mejora debe tener una métrica, una prueba y una condición de aceptación.

Métricas recomendadas:
- ASR: tasa de error, latencia y detección de final de turno.
- LLM: TTFT, tokens/s, tasa de cancelación, uso RAM/CPU y errores.
- TTS: latencia, muestras completas, interrupciones y fallos de AudioTrack.
- Memoria: recuperación correcta, Recall@k, MRR, contradicciones, PSS y latencia.
- Web/RAG: calidad de fuente, frescura, cobertura, citas y abstenciones correctas.
- Planificador: acciones correctas, pasos bloqueados, recuperaciones, operaciones duplicadas y confirmaciones.
- Conectores: autenticación, expiración, renovación, revocación, idempotencia, errores y E2E.
- Multimedia: tiempo hasta primera salida, duración total, memoria, calidad, cancelación y coste.
- Estabilidad: ANR, cierres, ApplicationExitInfo, PSS, temperatura y sesiones largas.

Validación en dispositivo objetivo y gama baja debe ser explícita. No extrapolar un resultado de emulador o CI a todos los teléfonos. Véase [validación en dispositivo](ORION_DEVICE_VALIDATION.md).

## 15. Autorreparación y evolución segura

La autorreparación actual es deliberadamente limitada: diagnóstico local y limpieza de caché desechable bajo acción explícita. No ejecutar scripts remotos, instalar APKs, sustituir modelos, modificar permisos o cambiar datos persistentes de forma autónoma.

Antes de habilitar recetas de reparación remota se necesita catálogo firmado, claves fijadas y rotación documentada, allowlist estricta, hash/firma, staging, rollback, auditoría y consentimiento contextual. No habilitar ejecución remota de código.

La mejora continua debe ser evaluada: detectar limitación → investigar alternativas → proponer cambio → medir → probar → revisar → aprobar → integrar → observar. No modificar pesos, código o políticas de forma autónoma.

## 16. Prioridades de desarrollo

Orden orientativo, revisable según fallos reales:

1. **Estabilidad y validación física:** voz, reproducción PCM, descargas, presión de memoria, cierres y migración SQLCipher.
2. **Conectores operativos:** cerrar autenticación y ciclo de vida de GitHub/Gmail; completar broker OAuth y adaptadores de publicación social con pruebas reales y credenciales de desarrollador.
3. **Seguridad centralizada:** confirmaciones de un solo uso, scopes mínimos, allowlists y autorización especial Vercel.
4. **Memoria:** resúmenes jerárquicos, recuperación episódica, benchmark independiente, contradicciones y control de privacidad.
5. **Razonamiento crítico:** evaluación de supuestos, contraejemplos, fuentes y resultados, sin exponer cadena privada de pensamiento.
6. **Navegación y conocimiento:** web segura, fuentes actuales, recuperación con procedencia y evaluación por dominio.
7. **Ingeniería:** ciclo GitHub/CI más robusto, sandbox seguro y validación reproducible.
8. **Marketing y creatividad:** habilidades especializadas, medición, adaptadores multimedia y configuración gratuita/local.
9. **Rendimiento:** aceleradores disponibles, streaming, cuantización, mmap y gestión adaptativa de memoria.
10. **UX:** simplificación incremental sin tocar el área protegida de llamadas/contactos.

No abrir demasiadas ramas que compitan por el mismo archivo o generen CI redundante. Agrupar cambios compatibles y mantener una única fuente de verdad por módulo.

## 17. Estado del trabajo al 29-11-2026

Estado verificado contra GitHub. Una PR fusionada en otra rama de trabajo no equivale a integración en `main`. Los checks solo validan el SHA exacto sobre el que se ejecutaron.

### Integrado en main

- **PR #91** — regresiones de tareas y telefonía: consulta de tareas atrasadas en singular/plural, fallback HH:MM, comprobación segura de notificaciones activas y reinicio del cursor de contactos reutilizado. Squash commit `81b2d748541bf1ef884c7577e27799c1ba2ebe75`. CI de calidad, APK debug y checks aislados: correctos.
- **PR #75** — razonamiento crítico y autorización Vercel de un solo uso ligada a operación/argumentos. Squash commit `3291bd5e5dafc3a84491e246665dd80b9b486ec3`. CI de calidad, APK debug y checks aislados: correctos.
- **PR #76** — estrategia especializada de marketing, atribución/KPI y routing que exige evidencia fresca. Squash commit `6de5f61c7a6536f2c544d2b09a9f863f1966f568`. CI de calidad, APK debug y checks aislados: correctos.
- **PR #77** — grafo conceptual multidominio para marketing, IA y multimedia, con asociaciones de baja confianza solo como pistas de recuperación y nunca como evidencia factual. Squash commit `f1f774b147d5b826b0e0c1c3c6428f32baf22895`. CI de calidad, APK debug y checks aislados: correctos.

### Integración social — reconstrucción limpia en validación

- Las PR #74, #79–#89 fueron fusionadas entre ramas apiladas, pero no en `main`. No deben describirse como conectores disponibles en la versión principal.
- La PR #73 es la base OAuth original, abierta contra main y con conflicto de integración.
- **PR #94** (`orion-social-integration-rebased-2026-11-29`) reconstruye el conjunto de conectores sociales sobre el HEAD actual de `main`, incorporando broker local PostgreSQL, OAuth, dispatcher, UI, vista previa/aprobación/publicación y pruebas. Está abierta como draft. Último HEAD conocido `14c1ddfb21b8cc679ab11c2ceb24b497a7993355`; checks de calidad/R8/JNI y APK debug pendientes en la última consulta; pruebas del broker y checks aislados correctos.
- En la auditoría de PR #94 se detectó que el cliente Android leía la respuesta HTTP completa antes de aplicar el límite. Se cambió a lectura acotada por bytes y se añadieron pruebas de límite exacto, exceso, UTF-8 y límite inválido. Esta corrección está en PR #94, no en main, hasta superar CI y revisión.
- Seguridad de publicación: vista previa, hash inmutable, aprobación de un solo uso y caducidad; los errores de resultado incierto no se reintentan automáticamente. Las credenciales de proveedor permanecen en el broker y no en Android.
- Bloqueos de producción: host HTTPS de broker y App Links verificados, secretos de proveedores, PostgreSQL dedicado con TLS verificado, permisos/aprobaciones de cada plataforma y pruebas E2E con cuentas reales. El stack local no demuestra despliegue productivo ni autenticación real. No se ha autenticado una cuenta social ni publicado contenido real.

### Ingeniería de software y CI

- **PR #3** — recuperación de logs y reparación supervisada desde Android. Sigue en draft y con conflictos contra main; no integrada. Un HEAD anterior presentó fallos de tareas/telefonía, parte de los cuales se abordaron por separado en PR #91. Reconciliar su diff y eliminar cambios duplicados antes de reabrirla.
- La recuperación de logs debe validar origen/host, tamaño comprimido y descomprimido, tipos de archivo y redacción de secretos. Los logs son datos no confiables y no autorizan comandos ni cambios. Cada propuesta de reparación necesita diff nuevo, validación independiente y aprobación expresa; no auto-commit ni auto-merge.
- **Vercel:** acceso de inspección de solo lectura autorizado; no se ha creado, modificado, desplegado ni consumido ningún recurso. La prohibición de cambios sigue activa.

Este registro es una fotografía de trabajo, no una prueba E2E. Un adaptador registrado o un CI verde no demuestra autenticación real, publicación, comportamiento físico del audio ni operación con proveedor. Para cada integración, comprobar PR, SHA, diff, cadena de dependencias y todos los checks del HEAD exacto.

## 18. Procedimiento de incorporación para otro ingeniero

Antes de empezar:
1. Leer este documento y los documentos técnicos enlazados.
2. Inspeccionar ramas, PRs, CI y estado del repositorio; no asumir que el documento histórico sigue actualizado.
3. Leer `README.md`, `docs/ORION_AUDIT_2026-11-28.md` y la documentación del módulo que se va a tocar.
4. Identificar capacidades verificadas frente a las que requieren configuración.
5. Comprobar restricciones de coste, permisos, privacidad y zona protegida de llamadas/contactos.

Al trabajar:
1. Formular un objetivo pequeño y una condición de aceptación medible.
2. Buscar primero alternativas gratuitas y locales.
3. Evitar dependencias nuevas salvo justificación.
4. Crear rama aislada y añadir tests de regresión.
5. No tocar Vercel ni otros recursos facturables sin autorización exacta.
6. Mantener compatibilidad, migraciones y datos del usuario.
7. Registrar cualquier limitación que no pueda resolverse sin hardware, credenciales o configuración externa.

Al terminar:
1. Revisar el diff y los riesgos.
2. Ejecutar tests específicos, suite y builds pertinentes.
3. Verificar los checks del SHA más reciente.
4. Actualizar este documento o los documentos técnicos afectados.
5. Abrir PR con evidencia, limitaciones y pasos manuales pendientes.
6. No declarar operativa una integración sin prueba real de extremo a extremo.

## 19. Regla final de dirección

**La prioridad es construir el ORION más capaz, útil, autónomo y fiable posible, ampliando sistemáticamente sus límites a coste cero siempre que sea viable.** Cada límite debe investigarse y atacarse con ingeniería, medición y alternativas. No se deben aceptar restricciones por inercia, pero tampoco eliminarlas a costa de seguridad, privacidad, estabilidad o gastos no autorizados.

ORION debe ser modular, local-first, verificable, transparente y evolutivo. Toda capacidad nueva debe demostrar que funciona; toda acción externa debe estar autorizada; todo dato importante debe conservar su procedencia; y toda mejora debe dejar el proyecto en una posición más estable y mantenible para el siguiente ingeniero.


## 20. Estado de continuidad — estabilidad de voz y diagnóstico (29-11-2026)

Esta sección complementa el registro histórico anterior y refleja las integraciones más recientes. Antes de continuar, comprobar siempre los SHA y checks actuales de GitHub.

### 20.1 Corrección crítica de Sherpa-ONNX / ONNX Runtime

- El informe del Samsung SM-A176B identificó `UnsatisfiedLinkError: cannot locate symbol OrtGetApiBase` al cargar `libsherpa-onnx-jni.so` durante la inicialización de `OfflineRecognizer`.
- Causa confirmada: Sherpa-ONNX v1.13.8 requiere ONNX Runtime 1.28.2; el artefacto Android de Maven Central usado anteriormente era 1.28.0. Ambas distribuciones incluían `libonnxruntime.so`, pero no eran ABI compatibles.
- **PR #100 integrada** mediante merge commit `f1cc3fb31c9230a4b72ea42741c2a864a9ca0fe4`. Se mantiene Sherpa v1.13.8, se obtiene la distribución Android oficial ONNX Runtime 1.28.2, se verifica SHA-256 `01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d` y se excluye el runtime Maven transitivo incompatible.
- Validación del APK: en arm64-v8a y x86_64 están presentes `libonnxruntime.so`, `libonnxruntime4j_jni.so` y `libsherpa-onnx-jni.so`; los símbolos/versions ELF inspeccionados corresponden a 1.28.2 y `OrtGetApiBase@@VERS_1.28.2` está exportado.
- CI del PR #100 pasó APK debug, Unit/Robolectric, R8/JNI y checks aislados. SHA-256 del APK inspeccionado: `edb366d0c940b4f579254a89272e9b67cf056d155c87cc3ca8f9f8527a06f04e`.
- Esta corrección elimina el conflicto de empaquetado observado, pero no sustituye la prueba física de arranque, escucha y transcripción repetida.

### 20.2 Protección adicional del ciclo de vida nativo y nueva telemetría

- **PR #104 integrada** mediante merge commit `912c8df09e4967135dca7ef83e1b68ecb3e14a64`.
- `OrionVoiceEngine` mide por separado la inicialización de Moonshine y Silero VAD mediante reloj monotónico; conserva también el tiempo agregado anterior.
- El log privado registra `VOICE event=model_load` con `moonshine_ms` y `silero_vad_ms`, inicio y fin de captura, latencia/duración/longitud de frases reconocidas y errores ASR.
- Privacidad: nunca registrar texto reconocido, muestras de audio, contactos, números de teléfono ni contenido conversacional. La telemetría nueva solo guarda métricas y eventos técnicos.
- Se registra disponibilidad de Acoustic Echo Canceler y Noise Suppressor, además del ID de sesión de AudioRecord. Los efectos siguen sin adjuntarse al motor principal: usa `VOICE_RECOGNITION` y la activación requiere A/B en hardware real antes de cambiar la ruta de audio.
- Se captura `LinkageError` en inicialización, decodificación y liberación de recursos nativos para convertir fallos JNI recuperables en errores operativos visibles. No se pueden capturar fallos fatales del proceso nativo, como SIGSEGV; para estos se conserva `ApplicationExitInfo` y el diagnóstico del sistema.
- CI del HEAD PR #104 `1c41d94115e9d7d7c173c7be80673e1378886690`: Unit/Robolectric, R8/JNI, APK debug y checks aislados completados con éxito. Runs: quality `46310663280`, APK `46310663263`, checks aislados `46310663241`.

### 20.3 Descarga de modelos y presión de memoria

- La descarga automática de modelos iniciales ya está implementada. En `VoiceLabViewModel.init`, `ensureInitialModelsDownloaded()` comprueba ASR, TTS y LLM y lanza instalación secuencial cuando falta alguno. La interfaz incluye progreso, pausa y reanudación manual; `ResumableHttpDownloader` conserva descargas parciales compatibles.
- El campo `activa=false` del informe representa el estado del job en el instante de captura, no una preferencia que deshabilite la función. Interpretarlo junto con los estados ASR/TTS/LLM y el campo `error`. La prueba pendiente es una instalación limpia en un dispositivo sin modelos, con red disponible, interrupción y reanudación.
- `OrionApplication.onTrimMemory/onLowMemory` registra presión y distribuye callbacks. `VoiceLabViewModel` agrupa callbacks y `ModelMemoryPressurePolicy` no libera modelos durante llamada o inferencia activa. El umbral actual es 700 MB; no modificarlo sin mediciones en hardware.
- La presión de memoria observada en el informe no explica el cierre al inicializar el micrófono: la causa demostrada era el símbolo JNI incompatible.

### 20.4 UI y aceleración

- **PR #103 integrada** mediante merge commit `13e6c7ac66dcedfc1ff2a18cfc7bf62774c1d865`. «Más» es una lista compacta de destinos; «Ajustes» conserva voz, personalidad y memoria en primer nivel y agrupa configuración técnica en «Ajustes avanzados». No eliminar opciones ni callbacks al simplificar la interfaz.
- El wrapper `llamacpp-kotlin 0.4.0` integrado en ORION sigue siendo CPU-only (`n_gpu_layers=0`); detectar GPU/Vulkan en el dispositivo no demuestra que exista un backend utilizable dentro del APK.
- Mantener CPU como fallback. GPU/Vulkan/OpenCL y LiteRT-LM requieren prototipo separado, artefactos/versiones/checksums/licencias fijados, detección real del backend, inferencia de prueba, benchmark térmico y de memoria y rollback. No añadir una dependencia de pago ni un servicio facturable. NPU no verificada en el Exynos 1330 del dispositivo de referencia.

### 20.5 Puerta de validación física obligatoria

El estado de CI no certifica el micrófono ni el comportamiento de audio del Samsung. La validación sigue pendiente y debe realizarse en el SM-A176B:

1. Instalar el APK de `main` posterior al merge #104.
2. Confirmar que Moonshine y Silero cargan; activar micrófono y comprobar que la aplicación no se cierra.
3. Dictar varias frases, verificar transcripción y latencia; detener y reiniciar la escucha al menos diez veces.
4. Probar altavoz y auriculares, interrupción, segundo turno y retorno de segundo plano.
5. Exportar el informe diagnóstico y comprobar `VOICE event=model_load`, `capture_started`, `transcript_ready`, `capture_stopped`, capacidades AEC/NS y cualquier error.
6. Si vuelve a cerrarse, reabrir la app y exportar el informe para correlacionar el último evento con `ApplicationExitInfo`; no declarar resuelto por el mero hecho de que CI esté verde.

Hasta superar esta puerta, clasificar la estabilidad de voz como **corrección de causa raíz integrada; validación física pendiente**, no como estabilidad certificada ni versión final de producción.


### 20.6 Build principal de pruebas posterior a PR #104

- HEAD `f11a408f24ec82c8a074ab93e0d658c704e5f244`: CI de `main` verde. Quality run `46311173794`; APK debug run `46311173751`. Unit/Robolectric, R8/JNI, APK debug y checks aislados completados con éxito.
- Artefacto debug instalable para validación física: artifact ID `15330316561`; tamaño 84,692,735 bytes; SHA-256 `e12d9f285d427e3142a6e412365a6d03f36df2f8bbc02e3b0c472ea85eee9291`.
- Inspección binaria del APK: ONNX Runtime y Sherpa JNI incluidos para arm64-v8a y x86_64; el runtime arm64 exporta `OrtGetApiBase@@VERS_1.28.2`.
- Smoke release minificado R8/JNI: artifact ID `15329822595`; APK unsigned SHA-256 `d2bd37067ddf784f21c1ddb2c6095d2c2294c9e32ee9ab6933d2b56277eee15e`. Solo para validación de empaquetado; no distribuir ni instalar como APK de usuario.
- El debug APK es un build de pruebas. No etiquetarlo como estable ni como release de producción hasta que el propietario complete los escenarios físicos del apartado 20.5 y devuelva el informe diagnóstico.


### 20.7 APK debug más reciente con los cambios integrados (29-11-2026)

- El código de la PR #107, commit de rama `ed68f62ad554964c6cb0abd88164c12ee842e2f4`, fue integrado en `main` mediante merge `cd86399836e42d2e584aab56dfcb96654f0db2f9`. El APK de CI de la PR corresponde al mismo contenido de aplicación que quedó integrado.
- CI de la PR #107: quality `46313215069`, APK debug `46313215104`, checks aislados `46313215080`; todos completados con éxito.
- Artefacto `ORION-debug-apk`, ID `15330333345`; APK 84,692,683 bytes; SHA-256 `9e633c0f9e898ae098754cda702433f490d186c637a450e1f87d13bbf809f384`.
- Inspección binaria independiente con `readelf`: en `arm64-v8a` y `x86_64`, `libonnxruntime.so` exporta `OrtGetApiBase@@VERS_1.28.2`; `libsherpa-onnx-jni.so` y `libonnxruntime4j_jni.so` solicitan `OrtGetApiBase@VERS_1.28.2`.
- APK de pruebas, no release de producción. La prueba física en el Samsung SM-A176B sigue pendiente; no declarar solucionado el cierre del micrófono hasta completar el protocolo 20.5.



### 20.8 Endurecimiento final del diagnóstico y memoria (29-11-2026)

- **PR #105 integrada** en `main`: merge commit `e8dabbb1dfb65512faf4f1843745f073c333c28c`. Añade regresiones para Android `TRIM_MEMORY_BACKGROUND` (nivel 40), `onLowMemory`, llamadas/inferencias activas y el límite exacto de 700 MB. No cambia la política ni el umbral.
- **PR #106 integrada** en `main`: merge commit `aa1fc01714ee051f6e2ead1b077f55814afa07c1`. `recordVoiceEvent` solo acepta nombres de evento y pares clave/valor de una lista cerrada; los valores también se validan por tipo (métricas numéricas, flags booleanos, fuente `VOICE_RECOGNITION`, ID de sesión numérico). Texto de transcripción, frases, teléfonos y campos arbitrarios se descartan. Se añaden tests unitarios.
- **PR #107 integrada** en `main`: merge commit `cd86399836e42d2e584aab56dfcb96654f0db2f9`. Se eliminan los overrides duplicados `MainActivity.onTrimMemory/onLowMemory`: `OrionApplication` ya registra y distribuye ambos callbacks. El dispatcher recibe ahora una sola notificación por callback de proceso y el log evita duplicados artificiales.
- Los tres PRs superaron los checks exigidos: Unit/Robolectric, R8/JNI, APK debug y checks aislados.
- Auditoría estática de ciclo de vida: `MainActivity.onStop()` llama a `onAppBackgrounded()` solo si no hay cambio de configuración; el ViewModel termina la sesión conversacional activa y detiene el reconocimiento independiente del micrófono. La acción es deliberada por privacidad/recursos; no descarga modelos instalados. `executeCallInternal()` libera el micrófono de ORION antes de transferir el foco al marcador telefónico. No hay evidencia estática de que esto cause el `UnsatisfiedLinkError`; la prueba de segundo plano/llamada sigue siendo física.
- La causa JNI queda corregida en el empaquetado y la telemetría ahora es segura por construcción. La aplicación todavía no se considera validada en hardware hasta completar el protocolo 20.5 en el Samsung SM-A176B.


---

## 21. Estado de la última auditoría (30-11-2026)

### 21.1 Integración y CI

- PR #121 está integrada en `main`; recupera la trazabilidad del pipeline de conversación y restringe el barge-in por voz a `SPEAKING`. Durante `PROCESSING`, VAD no cancela la generación LLM.
- PR #124 está integrada en `main`, commit `bf6f512c4a11d11a01b8713eea52f60e87c7e390`. Head validado: `8a62c27ecc1743e41ecaf68dc7f134c74383f143`.
- CI del SHA exacto: Build APK debug (run `46434412837`) **success**; ORION quality checks —Unit/Robolectric y R8/JNI— (run `46434412742`) **success**; checks aislados (run `46434412826`) **success**.
- APK debug generado: 84.768.275 bytes; SHA-256 `d6bafdacbcc3c0693d8fe32c39658c02ff2889f106f676696d1a50a892b575a0`. La compilación/CI no sustituye la prueba física.

### 21.2 Catálogo y conectores — cambio integrado

- `ConnectorDescriptor.operations` declara los nombres exactos que acepta cada provider.
- `ConnectorCatalog.synchronizedWith` copia operaciones y capacidades del provider activo; providers ausentes o marcados como stub no se promueven a implementados.
- `ToolCapabilityCatalog.synchronizedWith` construye la vista de planificación desde `ConnectorRegistry` y la cruza con `ConnectorActionGate.knownOperations`. Los conectores estáticos no anuncian operaciones antes de registrarse; el prompt del planificador recibe el registro activo.
- `ConnectorDispatcher` rechaza providers no implementados y operaciones no declaradas en su descriptor.
- Gmail permanece **solo lectura**: `search_messages`, `get_message` y `read_latest_message`. No se anuncia ni ejecuta creación de borradores o envío.
- Calendario: consulta con permiso desde UI y alta mediante `ACTION_INSERT` como **preparación UI**; no hay operación de calendario ejecutable desde el planificador.
- Maps: búsqueda de lugares es lectura; navegación abre una intención externa y **requiere confirmación/acción explícita**.
- GitHub y Social Broker: las escrituras/publicaciones requieren confirmación contextual y operaciones exactas allowlisted. Un provider registrado no implica cuenta conectada.
- La UI distingue **solo lectura**, **preparación UI**, **requiere confirmación** y **no implementado**.

### 21.3 Evidencia y baseline

Usar siempre etiquetas diferenciadas:
- **Código inspeccionado:** implementación visible, sin ejecución demostrada.
- **CI verificado:** pruebas superadas para un SHA exacto.
- **Verificado en dispositivo:** escenario físico completado en hardware/build registrados.
- **Heurístico:** indicio no confirmado.
- **Preparación UI / Requiere confirmación / No implementado:** describen el grado real de ejecución y autoridad.

`SupervisedImprovementPlanner` añade a cada propuesta criterios concretos de CI (unit/Robolectric y workflows verdes en SHA exacto) y prueba física (modelo, Android, build, pasos y resultado). Cuando no aplique hardware, debe justificarse y no marcarse como verificado en dispositivo.

### 21.4 Coste de integridad SHA-256 del LLM

- El GGUF Lite actual tiene tamaño fijado de **1.117.320.736 bytes** (~1,04 GiB). `ModelIntegrityManifest.verifySingleLargeFile` calcula SHA-256 leyendo secuencialmente el archivo completo con buffer de 128 KiB.
- La huella se comprueba contra el digest fijado. El resultado se cachea solo en memoria de proceso mediante ruta canónica, longitud, `lastModified` y SHA. Por tanto, el coste completo puede repetirse al iniciar un proceso nuevo; las comprobaciones posteriores dentro del mismo proceso pueden reutilizar el snapshot si longitud y fecha de modificación no cambian.
- El coste es principalmente E/S de almacenamiento, además de CPU para SHA-256; puede añadir demora al primer chequeo en almacenamiento lento y generar lectura de ~1 GiB. Su duración real en Galaxy A17 sigue sin medirse.
- El perfil **Ligero/Lite** usa actualmente Qwen2.5-1.5B-Instruct Q4_K_M, contexto de 2.048 tokens y descarga aproximada de 1.300 MB. Elegir Lite limita modelo/contexto/RAM frente a perfiles superiores, pero **no elimina** la verificación SHA-256 del mismo artefacto.
- Opciones futuras, no implementadas: mover el hash a una fase de verificación en segundo plano manteniendo el LLM bloqueado hasta completarla; medir y exponer progreso/tiempo; estudiar atestación persistente respaldada por el sistema de archivos solo si Android/device la soportan. No omitir el hash ni confiar solo en tamaño/mtime como sustituto criptográfico.

### 21.5 Privacidad y secretos

- Los eventos estructurados usan allowlists y omiten mensajes libres de excepciones.
- Los informes exportables y las propuestas supervisadas reciben una segunda pasada de redacción para patrones de API keys, credenciales Fish Audio/Social Broker, bearer/access/session tokens y JWT.
- La redacción es defensa adicional **heurística**, no garantía de detección de cualquier secreto arbitrario. No introducir secretos en nombres, argumentos, logs, propuestas ni datos de prueba.
- Las pruebas de regresión cubren etiquetas de credenciales Fish Audio y Social Broker. La comprobación física definitiva exige inspeccionar un informe real tras errores de autenticación provocados de forma controlada.

### 21.6 Validación física pendiente

- Protocolo en `docs/ORION_DEVICE_VALIDATION.md`: instalación limpia, descargas/reanudación, pérdida de red, diez turnos ASR/LLM/TTS, permisos de micrófono/notificaciones/calendario/teléfono, recordatorios en Doze y revisión de privacidad de exportación.
- Dispositivo primario propuesto: Samsung Galaxy A17 5G (SM-A176B). Si se usa otro, registrar modelo, SoC, RAM, Android, versión ORION, SHA del APK y evidencias.
- Estado: **NO EJECUTADO**. Ninguna capacidad nueva debe etiquetarse como «verificado en dispositivo» hasta recibir resultados físicos reproducibles.

### 21.7 Puntos abiertos de auditoría

1. Ejecutar la validación física completa y registrar resultados; CI no sustituye este paso.
2. Medir latencia ASR/LLM/TTS, primera muestra de audio, PSS/RAM pico y comportamiento térmico en el dispositivo objetivo.
3. Medir el tiempo real de la verificación SHA-256 en almacenamiento del dispositivo y decidir si hace falta una fase de verificación en segundo plano.
4. Probar Fish Audio y Social Broker en dispositivo con credenciales de prueba y revisar el informe exportado tras errores controlados.


## 22. Auditoría 2026-12-01 — rollback de modelos nativos al iniciar conversación

- Base remota: `main` en `6c4705005cb2a6457bfac6b613116b531b548f69`, ORION 0.8.4 / versionCode 16. No se restauró ninguna versión previa.
- CI de ese SHA: quality `46596086058` (Unit/Robolectric: **732 tests, 0 failures/errors/skips**; R8/JNI success), debug APK `46596086210` success y CodeQL `46596086062` success. Resultados de pruebas artifact `15462605199`.
- APK debug de main descargado desde artifact `15461746952`, tamaño 96,332,595 bytes; SHA-256 `8141249ddd3ca75fa825048756fabbc92c8ffd34099d16b1b33a237569e2658a`. Es build debug, no release ni validación física.
- La PR #154 detectó que el arranque en main cargaba ASR → TTS → LLM. El preflight de RAM del LLM podía rechazar la carga después de reservar memoria nativa de ASR/TTS; el catch no liberaba esos motores. PR #154 tiene CI verde, pero su base era el commit `3b9d195`, anterior al main actual, y no se fusionó.
- Se creó una rama limpia desde el HEAD actual: `fix/orion-startup-rollback-mainline-2026-12-01`. Cambios: LLM primero; serialización de startup/rollback con Mutex; liberar motores parcialmente cargados tras fallo, cancelación, invalidez de sesión, rechazo de routing/captura y excepción. Las solicitudes externas de liberar RAM esperan al startup y vuelven a comprobar la sesión; no cambian umbrales de RAM ni UI.
- Pruebas nuevas: fallo ASR después de cargar LLM; fallo TTS después de cargar LLM y ASR; rechazo de captura de micrófono; cancelación durante carga ASR, rollback y reintento limpio. Las cuatro pruebas se añadieron pero aún no se ejecutaron en esta rama.
- Commit de código antes de las actualizaciones documentales: `f7f4539cb94c1cd44e4f3e7c5ad402cc322ae6a2`; las pruebas están en `da8b5027bbc583bc2b4e7e84e04a3e1f364aaebc`. CI de la rama pendiente. No se declara compilación/test aprobados ni APK de esta rama.
- Validación física en Galaxy SM-A176B: pendiente. La evidencia de baja RAM (2,718 MB disponibles frente a ~2,814 MB estimados) procede del informe previo y motiva el cambio; no demuestra que este parche resuelva el comportamiento en dispositivo.
- Siguiente: ejecutar CI en SHA exacto, revisar resultados y APK; inspeccionar las rutas de rollback; mantener draft hasta completar reinicio repetido de llamadas y memoria en dispositivo.


## 23. Automejora supervisada, clasificación y métricas (01-12-2026)

- PR #177: clasificador detallado local con señales multi-intención y confianza heurística; no calibrada.
- PR #187: benchmark offline de 24 ejemplos sintéticos; útil como regresión inicial, no como evaluación representativa.
- PR #186: feedback explícito por turno, razones estructuradas, local y sin texto libre.
- PR #188: observaciones de turno exitoso (ID, dominio, completado, latencia, fecha); máximo 250 / 30 días; no conserva prompts, respuesta, adjuntos ni transcript. Rating se enlaza mediante ID y solo afecta métricas.
- PR #190: dashboard de diagnóstico con refresco y borrado local confirmado; pendiente CI.
- El circuito es supervisado: no actualiza pesos ni se auto-modifica. Métricas requieren volumen y comparación; no inferir causalidad del rating.
- Integradas #153 búsqueda web, #155 adjuntos, #156 avatar modes, #157 reasoning, #176 startup rollback, #177 classifier, #186 feedback y #187 benchmark; #188 observación local. #190 pendiente.
- Validación CI verde de cada merge; validación física en Galaxy SM-A176B sigue pendiente para inicio/llamada, memoria, audio, avatar, adjuntos y comportamiento sostenido.


## 24. APK update signing continuity (01-12-2026)

- The currently distributed CI debug APK from PR #127 (commit `615973c3`, run `46494034690`) was signed by the runner-generated debug key because the `ORION_DEBUG_KEYSTORE_BASE64` secret failed decoding. Workflow log confirms fallback.
- The current CI APK from run `46602921380` was likewise generated with a runner key. Certificate SHA-1 fingerprints extracted from APKs differ: previous `f80953229b0b29abf202df22b6808621f680c8ab`; later `e778713623cc432f4bdb52cb28a4f07fcc005b16`. These fingerprints are not interchangeable for Android update installs.
- Private key for the old ephemeral signature is not present in the repository or artifact and cannot be recovered from the APK. Same applicationId + different signer means Android rejects in-place install; uninstall/reinstall is required, which clears private app data. Current app manifest has `allowBackup=false` and no backup/export path. Do not instruct the user to uninstall until confirming data preservation needs.
- A new stable PKCS12 key is generated outside the public repository for future builds. Configure all four repository secrets (base64 keystore, store password, alias, key password) and keep the keystore private; never commit it. The new key cannot retroactively match the old ephemeral certificate.
- Release delivery is blocked on confirming the install/data-loss path. The current APK is technically installable, but it is not an in-place update signer for the previously distributed artifact.
