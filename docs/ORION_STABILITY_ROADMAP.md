# ORION — Roadmap de estabilidad de voz

Fecha de revisión: 2026-11-29  
Rama base: `main`  
Commit base de revisión: `87f79e5d68df2d5b0262ed7f1255c92a5f8e988a`  
Estado: fase 0.8.2 integrada en `main` mediante PR #28. La validación en dispositivo físico sigue pendiente.

## Objetivo de fase

Priorizar que ORION complete turnos de voz repetidos sin cierre del proceso, que TTS reproduzca el audio íntegro y que los errores de salida no interrumpan la respuesta textual. No modificar UI ni eliminar capacidades existentes.

## Fase 0.8.2 — Audio playback reliability (integrada; validación física pendiente)

### Cambios implementados en la rama

- El bucle PCM ahora considera fallo los resultados de escritura de AudioTrack iguales a cero, negativos, mayores que el tamaño solicitado o excepciones. No puede informar éxito después de truncar un bloque.
- Los writes parciales positivos se reintentan hasta completar el bloque.
- La escritura y el acceso a AudioTrack se serializan con el lock de sesión; el stop/release no puede liberar el track en medio de una llamada de escritura. La cancelación se comprueba entre bloques.
- `finishSessionGracefully()` espera, con timeout, a que el playback head consuma las muestras aceptadas antes de pausar y vaciar. Esto evita descartar el buffer final inmediatamente después de la síntesis. Si el dispositivo no avanza el playback head, el drenaje termina por timeout.
- Cada sesión tiene un generation ID: si comienza, se detiene o se libera una sesión nueva mientras la anterior está drenando, el fin de sesión obsoleto no puede pausar ni vaciar el AudioTrack nuevo. Stop/release y el cambio de sesión se serializan con el lock.
- Las excepciones de inicialización/salida de audio se capturan en el consumidor TTS y se notifican mediante el callback de diagnóstico. Se conserva el texto generado y el turno no se cancela solo por un error de salida de audio.
- Los cambios se limitan al motor de audio y al pipeline de conversación; no hay cambios de interfaz.

### Pruebas automatizadas añadidas

Archivo: `app/src/test/java/com/orion/voicelab/audio/AudioPlaybackEngineTest.kt`

- PCM vacío y conteo negativo inválido.
- Chunking limitado y completo.
- Writes parciales y continuación.
- Resultado cero, negativo, mayor que el solicitado y excepción.
- Cancelación entre bloques.

CI del commit `51b8cb1479fd0adfbae626f1058e8ef33bf75f75` (PR #28): Unit/Robolectric, R8/JNI y APK debug completaron con éxito. Las pruebas específicas ampliadas de AudioPlaybackEngine también quedaron incluidas en la suite verde. Los artefactos se generaron; la comprobación de audio real aún requiere el teléfono.

### Criterios de salida de fase

1. CI unit/Robolectric completo verde. Cumplido en HEAD actual.
2. Build debug APK exitoso y artefacto disponible. Cumplido.
3. Build release minificado y verificación JNI/R8 verde. Cumplido.
4. Prueba física con al menos diez turnos consecutivos, voz audible íntegra, interrupción y recuperación tras error de audio. Pendiente.
5. Exportación de diagnóstico después de una sesión y revisión de errores/memoria; ningún cierre no explicado. Pendiente.

La fase no se considera terminada hasta cumplir la validación física; CI por sí solo no prueba la reproducción en un dispositivo real.

## Auditoría de CI y cambios posteriores

- PR #27 (episodic memory), head 890da133f9e51799a74405171f1a2634e1a51bc7: todos los workflows verdes (Unit/Robolectric, R8/JNI, APK debug y checks aislados). Se corrigieron los test builders para incluir migración 5→6 y el atributo includeSubdomains=false de IPs en network security XML.
- PR #28 (esta rama), head 66055f75a5c0ee1a86149a196a13d15b51dd8617: todos los workflows verdes. R8 minificado/JNI, Unit/Robolectric, APK debug y checks aislados correctos.
- No se declara validación física. Los workflows prueban compilación y pruebas automatizadas, no el audio real del dispositivo.

## Incidente crítico: cierre al activar micrófono (29-11-2026)

- Reportado en prueba física: la aplicación se cierra al activar el micrófono. La estabilidad de voz queda bloqueada y no se considera resuelta.
- PR #99 integrado en `main` (commit `121539c5d7073d48b19ec006893cf928acf00cc5`): añade breadcrumbs persistentes de arranque en el log privado para Moonshine, Silero VAD, preparación de AudioRecord y activación; muestra el estado en UI; captura `OutOfMemoryError` de inicialización y presenta mensaje recuperable.
- CI del PR #99: APK debug, Unit/Robolectric, R8/JNI y checks aislados completados con éxito. Esto valida compilación y tests, no reproduce ni descarta el fallo en el Galaxy.
- Artefacto diagnóstico del PR: SHA-256 APK `8c6db3382b9243ba00adaf50bf3e8d7988d2ec4e5e629f3b541179286117b985`. Esperar a build de `main` posterior al merge para considerar enlace de build oficial.
- Siguiente paso: instalar build de `main`, intentar activar micrófono, y si vuelve a cerrarse reabrir ORION y exportar informe técnico. El último `STARTUP` en `orion_diagnostics.log` localiza la última fase alcanzada; `ApplicationExitInfo` puede revelar OOM, crash nativo o terminación del sistema.

## Pendiente

- Mantener CI verde si hay nuevos commits de documentación o código.
- Revisar la nueva compilación de debug en `main` y descargar/verificar el APK, sin confundir un artefacto CI con una versión validada en el teléfono.
- Probar físicamente el audio y exportar el informe de diagnóstico.
- Auditar por separado `MainActivity.onStop()` / `VoiceLabViewModel.onAppBackgrounded()` con registros del dispositivo; no se ha demostrado que sean la causa del cierre.
- Investigar cierres nativos/OOM con `ApplicationExitInfo`, PSS y trazas del último evento ASR → LLM → TTS → playback.
- Mantener la UI congelada durante esta fase.

## Registro de cambios

- Base inicial de la fase: `6ca36aab9e74b0d3180cacf16162d2478c473c1f`.
- Primer commit de implementación: `f8f96b5e02c1a08dd3e107844ab9695133d0c531` (AudioTrack).
- Segundo commit: `c152976942a10d4216ec8d1b5ea983fcc9776b89` (errores TTS conservando texto).
- Tercer commit: `41e7acf04a248f8475bb1dacf1f14cd7927a8cf4` (pruebas PCM iniciales).
- Cuarto commit: `f8b56fb3cac38e2aa59a17b78f1e54a743f76253` (assertions exactas y cancelación previa).
- Quinto commit: `f78ba027530749ebdb5b6d4bc7009abc8f400054` (diagnósticos etiquetados como Voz TTS).
- Sexto commit: `83ce3bf6643321b628146b9e3c2fd4c32ac42c54` (rechazar sampleCount negativo).
- Séptimo commit: `724f2a9b1a9e3b8c94f0d67b2a8e57bcf097a422` (regresión para sampleCount inválido). 
- Unit/Robolectric: 447/447 correctas, 0 fallos (run 46237446112).
- Debug APK: build y upload correctos (run 46237446126; artefacto 15300163012, 88.9 MB).
- APK extraído y verificado: `app-debug.apk`, SHA-256 `dc9e29806594ce6a8fe14866d9847eb555e6cb4417d5fb5d3da5faef9fa789dc`.
- Release minificado/R8/JNI: verde en el HEAD actual (run 46237781322).
- Checks aislados: correctos (run 46237446143). 
- PR #28 fusionada en `main`; commit de integración `322de065f6d1c8747b140606cd54c35710f51563`.
- Validación física: pendiente.

## Diagnóstico y corrección ONNX Runtime (29-11-2026)

- Informe físico del Samsung: `UnsatisfiedLinkError: cannot locate symbol OrtGetApiBase` al cargar `libsherpa-onnx-jni.so` durante la inicialización de `OfflineRecognizer`. No era un fallo de permisos, AudioRecord ni presión de memoria.
- Causa: Sherpa-ONNX `v1.13.8` está compilado contra ONNX Runtime `1.28.2`, mientras que Maven Central publica `onnxruntime-android:1.28.0`. Ambos incluyen `libonnxruntime.so` y la selección de una versión incompatible provoca el fallo de enlace nativo.
- PR #100 integrado en `main` (commit `f1cc3fb31c9230a4b72ea42741c2a864a9ca0fe4`): conserva Sherpa `v1.13.8`, descarga la distribución Android oficial de ONNX Runtime `1.28.2` desde `csukuangfj/onnxruntime-libs`, verifica su SHA-256 antes de usarla como AAR local y excluye la dependencia Maven antigua transitiva.
- Validación CI del PR #100: APK debug, tests/Robolectric, R8/JNI y checks aislados completados con éxito.
- Inspección ELF del APK: en `arm64-v8a` y `x86_64`, `libonnxruntime.so`, `libonnxruntime4j_jni.so` y `libsherpa-onnx-jni.so` declaran `VERS_1.28.2`; `libonnxruntime.so` exporta `OrtGetApiBase@@VERS_1.28.2`.
- APK de depuración validado (SHA-256 `edb366d0c940b4f579254a89272e9b67cf056d155c87cc3ca8f9f8527a06f04e`). La prueba física en el Samsung sigue pendiente: cargar Moonshine, activar el micrófono, transcribir, detener y repetir.

## Instrumentación de carga ASR/VAD y robustez JNI (integrada; validación física pendiente)

- PR #104 integrada en `main` (merge commit `912c8df09e4967135dca7ef83e1b68ecb3e14a64`). La carga de Moonshine y la carga de Silero VAD se miden por separado con reloj monotónico.
- El tiempo agregado de carga sigue conservándose para no romper los informes existentes.
- Se añade un evento privado `VOICE` `event=model_load` con `moonshine_ms` y `silero_vad_ms`; el informe de diagnóstico podrá distinguir qué inicialización consume tiempo.
- No se cambia el proveedor, número de hilos, parámetros VAD ni el comportamiento de captura. Es instrumentación de bajo riesgo para medir antes de optimizar.
- CI del HEAD PR #104 `1c41d94115e9d7d7c173c7be80673e1378886690`: Unit/Robolectric, R8/JNI, APK debug y checks aislados completados con éxito (quality run `46310663280`, APK run `46310663263`, isolated checks `46310663241`).

- La misma instrumentación registra eventos de captura iniciada/detenida, frases reconocidas (solo duración, latencia y longitud; nunca el texto ni el audio) y errores recuperables. Esto permite saber si una sesión llegó a capturar audio y si el ASR devolvió frases, sin introducir contenido privado en el informe.

- Se registra si el dispositivo ofrece AEC y Noise Suppressor y el ID de sesión de AudioRecord. No se activan los efectos en esta fase: el motor principal usa `VOICE_RECOGNITION` y cambiar la ruta/procesamiento antes de medir podría degradar ASR o introducir regresiones. La activación queda condicionada a pruebas A/B de voz real.

- El motor de voz captura explícitamente `LinkageError` durante la inicialización de ASR/VAD, la decodificación y la liberación de recursos nativos; lo convierte en un error operativo visible, en lugar de dejar que un fallo JNI recuperable mate el proceso desde un hilo de trabajo. No puede interceptar fallos nativos fatales como SIGSEGV; esos siguen dependiendo de `ApplicationExitInfo` y los diagnósticos del sistema.

## Descarga inicial y presión de memoria: auditoría de estado

- La descarga automática ya existe: `VoiceLabViewModel.init` llama a `ensureInitialModelsDownloaded()`, que comprueba ASR/TTS/LLM y lanza la instalación secuencial si falta alguno. Hay progreso, pausa, reanudación manual y descargas parciales reanudables. `activa=false` en el informe representa que el job no estaba ejecutándose en el instante de captura; no es un interruptor de configuración. Si los modelos no estaban completos, debe revisarse `error` y repetirse la prueba de instalación limpia con red disponible.
- Android `onTrimMemory` y `onLowMemory` ya se registran en `OrionCrashDiagnostics`; el dispatcher difiere y agrupa callbacks. `ModelMemoryPressurePolicy` evita liberar modelos durante llamada/inferencia activa y libera cuando hay RAM baja o presión de fondo/crítica. Las pruebas unitarias cubren estos invariantes. No cambiar el umbral de 700 MB sin medición física.
- PR #103 integrada en `main` (merge commit `13e6c7ac66dcedfc1ff2a18cfc7bf62774c1d865`) simplificó «Más» y «Ajustes» mediante divulgación progresiva; las opciones técnicas siguen disponibles en «Ajustes avanzados».
- La GPU/Vulkan detectada por el dispositivo no implica backend disponible en ORION. El wrapper llama.cpp 0.4.0 sigue CPU-only; Vulkan/OpenCL/LiteRT-LM requieren prototipo separado, artefactos fijados y benchmark real. No activar un backend experimental antes de estabilizar voz.



## Build principal posterior a PR #104

- HEAD de documentación/estabilidad: `f11a408f24ec82c8a074ab93e0d658c704e5f244`.
- CI de `main`: quality run `46311173794` y APK debug run `46311173751`, ambos completados con éxito; Unit/Robolectric, R8/JNI, APK debug y checks aislados verdes.
- Artefacto instalable de pruebas: `ORION-debug-apk`, artifact ID `15330316561`, APK SHA-256 `e12d9f285d427e3142a6e412365a6d03f36df2f8bbc02e3b0c472ea85eee9291`, tamaño 84,692,735 bytes.
- Inspección del APK debug: bibliotecas ONNX Runtime y Sherpa JNI presentes para arm64-v8a y x86_64; `libonnxruntime.so` exporta `OrtGetApiBase@@VERS_1.28.2`.
- El smoke APK release minificado también pasó R8/JNI (artifact ID `15329822595`); es un APK unsigned de validación y no debe instalarse como build de usuario.
- La validación en el Samsung SM-A176B continúa pendiente. El APK debug anterior es candidato de prueba, no una versión certificada por prueba física.


## APK debug integrado y verificación ELF (29-11-2026)

- PR #107, commit de rama `ed68f62ad554964c6cb0abd88164c12ee842e2f4`, integrada en main mediante merge `cd86399836e42d2e584aab56dfcb96654f0db2f9`.
- CI PR #107: quality `46313215069`, APK `46313215104`, checks aislados `46313215080`; todos verdes.
- Artefacto `ORION-debug-apk` ID `15330333345`; APK 84,692,683 bytes; SHA-256 `9e633c0f9e898ae098754cda702433f490d186c637a450e1f87d13bbf809f384`.
- `readelf` confirma `OrtGetApiBase@@VERS_1.28.2` exportado por ONNX Runtime y requerido por Sherpa JNI en arm64-v8a y x86_64.
- La validación en el Samsung SM-A176B sigue pendiente; el APK es de pruebas y no está certificado como release estable.


## Refuerzo de memoria, privacidad y ciclo de vida (29-11-2026)

- PR #105 integrada (merge `e8dabbb1dfb65512faf4f1843745f073c333c28c`): cobertura de nivel Android 40, low-memory, llamada/inferencia activas y umbral 699/700 MB. Solo tests.
- PR #106 integrada (merge `aa1fc01714ee051f6e2ead1b077f55814afa07c1`): allowlist cerrada de eventos y campos de telemetría de voz; valores numéricos/booleanos tipados; texto y PII descartados. Tests de privacidad verdes.
- PR #107 integrada (merge `cd86399836e42d2e584aab56dfcb96654f0db2f9`): elimina la doble escritura de `onTrimMemory` y `onLowMemory` en MainActivity; OrionApplication queda como único origen de eventos y dispatcher.
- Auditoría estática: al salir de primer plano, ORION detiene la escucha y finaliza su sesión conversacional activa sin borrar modelos de disco; antes de lanzar una llamada telefónica, libera el micrófono. Validación de comportamiento en llamadas/interrupciones/segundo plano aún requiere Samsung físico.


## Presupuesto estricto del historial de contexto (29-11-2026)

- Se corrige un caso límite en `ContextPromptBuilder.trimHistoryToBudget`: el mensaje actual del usuario se conserva íntegro, pero puede consumir por sí solo todo el presupuesto y dejar fuera el historial anterior.
- El presupuesto de `maxChars` limita el contexto previo e incluye el overhead por mensaje; el turno actual se reserva completo porque `ChatPromptFormatter` aplica después el límite real de la ventana del modelo y rechaza mensajes actuales que no quepan.
- Se añaden pruebas para el turno actual sobredimensionado, la exclusión de SYSTEM, la retención del historial dentro del presupuesto y el caso en que el turno actual consume todo el presupuesto.
- No se trunca ni se pierde silenciosamente texto del usuario, no se cambia el tamaño global de contexto, el modelo ni la ruta de inferencia.


## Auditoría diaria y revisión de PRs (30-11-2026)

### Estado remoto auditado
- Rama por defecto: `main`; HEAD auditado: `25498db2f41f3cff820f5a3dc3d6f3c5ee5ac851`.
- El último commit de main corrige la continuidad multi-turno, limpia audio de captura, libera modelos nativos al finalizar/background y ocultar ORION, conserva la respuesta textual antes de TTS y limita la espera TTS. La UI permanece sin cambios en ese commit.
- No se obtuvo un estado de CI de main mediante el conector en esta auditoría; los workflows PR se registran por separado y no se extrapolan a main.

### PR #113 — 0.8.2, evitar bloqueos de respuesta
- Rama `fix/conversation-reply-timeout-0.8.2`, HEAD `d5b129dc939826c06d256ecea3305780a6cb22bf`, dos commits por delante y cero por detrás de main.
- Cambios: timeout de 6 s en verificación y timeout de 5 s en callback de persistencia; versión app 0.8.2 / versionCode 14. Dos archivos cambiados, sin UI.
- CI observado: checks aislados `46386617411` completados con éxito; debug APK `46386617483` completado con éxito; quality `46386617444` seguía en ejecución (R8/JNI y Unit/Robolectric en curso). No declarar quality verde hasta que finalice.
- Revisión estática: el timeout de verificación devuelve el borrador cuando la verificación no responde; sin embargo, una excepción normal lanzada por `responseVerifier` aún cae al catch exterior y puede cancelar el turno. El catch de persistencia debe repropagar `CancellationException` en lugar de tratarla como un fallo ordinario. La PR no añade pruebas para esos caminos. Próximo trabajo: corregir ambas rutas y añadir regresiones; conservar el scope sin UI.

### PR #112 — trazas, memoria y razonamiento
- Rama `diagnostics/continuous-voice-turn-tracing-2026-11-30`, HEAD `3f415cdb4c90381c0d491af0396346ba0b99b1f8`, 32 commits por delante de main, cero por detrás.
- CI del HEAD: Unit/Robolectric 660 tests, 0 failures, 0 skipped; R8 minificado/JNI, APK debug y checks aislados completados con éxito (runs `46337644974`, `46337645000`, `46337645010`). En checks aislados Python/Node fueron omitidos por detección de proyecto.
- Artefacto APK debug `15341215739`, 84,722,831 bytes extraído; SHA-256 `bdfa6edf18cc4cfa9ca88be6f2c35f6b2258452b94fe6b9524c6c39f155eca25`. Es un build de prueba, no validado físicamente.
- Incluye trazas por etapas de turno, fingerprints de fallos, compactación de memoria y prompt, razonamiento crítico y Archivo Maestro. También contiene cambios de interfaz en `OrionVoiceLabScreen.kt` y `OrionMoreScreen.kt` (nuevo panel de diagnóstico, compartir informe, animación de voz y retirada de la sesión de laboratorio independiente), además de reintentos de descarga. Esto excede el congelamiento de UI y mezcla alcances; PR se devuelve a draft y se solicita separar/reducir UI y añadir pruebas de diez turnos consecutivos antes de reabrir/mergear.
- Comentario de auditoría publicado en el PR; no se fusiona.

### Criterios y bloqueos actualizados
- CI automatizado: PR #112 verificado verde; PR #113 quality aún pendiente en el momento de esta revisión.
- APK debug: #112 descargado y hash verificado, pero no instalar como candidato final mientras el PR permanezca en draft. #113 debug build fue exitoso; artefacto pendiente de inspección/descarga.
- Validación física en Galaxy SM-A176B: pendiente; no se han probado diez turnos consecutivos, voz audible íntegra, barge-in, ciclo background/foreground, ni exportado un diagnóstico posterior a la reproducción.
- Mantener la interfaz congelada. No fusionar #112. Próxima fase: endurecer #113 con regresiones para verificador/persistencia/cancelación y revisar el CI de su HEAD exacto antes de decidir.


### Actualización de PR #113 (30-11-2026; revisión incremental)
- HEAD actual: `955d32cef9b89634fc2a0e47606aaf5744eacde6`; 17 commits ahead y 1 detrás (la diferencia es el commit documental de main `60fd6d0`). PR sigue draft.
- Versionado: 0.8.3 / versionCode 15. Scope sin cambios de UI; 8 archivos.
- Se corrigió el caso donde una excepción de `responseVerifier` cancelaba el turno: ahora se conserva y entrega el borrador, con diagnóstico. El timeout sigue siendo 6 s.
- La persistencia conserva el texto visible y no bloquea TTS; se repropaga `CancellationException` en lugar de tratarla como fallo ordinario. Timeout 5 s.
- Se corrigió la llamada de exportación a `recordEvent` mediante argumentos nombrados, evitando desalineación de tipos.
- Añadidas 4 regresiones: 10 turnos consecutivos con fallo de verificación, timeout de verificador, excepción de persistencia y cancelación durante persistencia.
- Trazabilidad: IDs de evento por sesión, rotación del log con backup, historial acotado y error de exportación. Revisar privacidad de mensajes genéricos antes de integrar.
- CI del HEAD exacto: isolated `46387810791` verde; debug `46387810810` en curso; quality `46387810669` en cola. Las nuevas pruebas aún no se han ejecutado. No se declara APK ni quality aprobados.
- Sincronización pendiente con el commit documental actual de main antes de merge. La prueba física continúa bloqueando la declaración de fase estable.


## Auditoría 2026-12-01 — rollback de modelos nativos al iniciar conversación

- Base remota: `main` en `6c4705005cb2a6457bfac6b613116b531b548f69`, ORION 0.8.4 / versionCode 16. No se restauró ninguna versión previa.
- CI de ese SHA: quality `46596086058` (Unit/Robolectric: **732 tests, 0 failures/errors/skips**; R8/JNI success), debug APK `46596086210` success y CodeQL `46596086062` success. Resultados de pruebas artifact `15462605199`.
- APK debug de main descargado desde artifact `15461746952`, tamaño 96,332,595 bytes; SHA-256 `8141249ddd3ca75fa825048756fabbc92c8ffd34099d16b1b33a237569e2658a`. Es build debug, no release ni validación física.
- La PR #154 detectó que el arranque en main cargaba ASR → TTS → LLM. El preflight de RAM del LLM podía rechazar la carga después de reservar memoria nativa de ASR/TTS; el catch no liberaba esos motores. PR #154 tiene CI verde, pero su base era el commit `3b9d195`, anterior al main actual, y no se fusionó.
- Se creó una rama limpia desde el HEAD actual: `fix/orion-startup-rollback-mainline-2026-12-01`. Cambios: LLM primero; serialización de startup/rollback con Mutex; liberar motores parcialmente cargados tras fallo, cancelación, invalidez de sesión, rechazo de routing/captura y excepción. Las solicitudes externas de liberar RAM esperan al startup y vuelven a comprobar la sesión; no cambian umbrales de RAM ni UI.
- Pruebas nuevas: fallo ASR después de cargar LLM; fallo TTS después de cargar LLM y ASR; rechazo de captura de micrófono; cancelación durante carga ASR, rollback y reintento limpio. Las cuatro pruebas se añadieron pero aún no se ejecutaron en esta rama.
- Commit de código antes de las actualizaciones documentales: `f7f4539cb94c1cd44e4f3e7c5ad402cc322ae6a2`; las pruebas están en `da8b5027bbc583bc2b4e7e84e04a3e1f364aaebc`. CI de la rama pendiente. No se declara compilación/test aprobados ni APK de esta rama.
- Validación física en Galaxy SM-A176B: pendiente. La evidencia de baja RAM (2,718 MB disponibles frente a ~2,814 MB estimados) procede del informe previo y motiva el cambio; no demuestra que este parche resuelva el comportamiento en dispositivo.
- Siguiente: ejecutar CI en SHA exacto, revisar resultados y APK; inspeccionar las rutas de rollback; mantener draft hasta completar reinicio repetido de llamadas y memoria en dispositivo.


## Actualización 2026-12-02 — protección de modelos durante generación en segundo plano

**Base remota auditada:** `main` en `2688a1ce6366e393296fb9d2a3caa7681b9e5891` (ORION 0.8.7, versionCode 16).  
**Rama de trabajo:** `fix/orion-background-model-release-guard-0.8.8`.  
**Estado:** PR #201 en draft; CI completa verde en head `814a7b66aad7159e9b058d48e01e5a849d69a21b`; validación física pendiente.

### Hallazgo

La implementación de `ConversationEngine.isBusy()` cubre llamada activa, turno de voz y reproducción, pero no necesariamente una generación de chat independiente. `LocalLanguageModel.isGenerating` sí representa esa actividad. En el código anterior, `onAppBackgrounded()` podía solicitar `releaseLoadedModels()` mientras el chat seguía generando. El LLM llama a `unload()` para invalidar la generación y liberar el contexto nativo, por lo que la liberación prematura podía interrumpir una respuesta en curso.

Este hallazgo identifica una ruta concreta de interrupción de inferencia durante el ciclo de vida; no demuestra que sea la causa histórica de un cierre fatal del proceso.

### Cambios implementados en la rama

- Añadida `ModelReleaseSafetyPolicy`, que bloquea la liberación si el motor está ocupado o el LLM está generando.
- `ConversationEngine.releaseLoadedModels()` comprueba la política antes de solicitar el lock de arranque y vuelve a comprobarla dentro del lock, incluida la ruta diferida.
- `VoiceLabViewModel.onAppBackgrounded()` detiene primero el listener independiente y solo solicita la liberación cuando no hay llamada/turno/reproducción ni inferencia LLM activa.
- Sin cambios de interfaz, permisos, modelos predeterminados ni umbrales de RAM.

### Pruebas añadidas

Archivo: `app/src/test/java/com/orion/voicelab/data/ModelReleaseSafetyPolicyTest.kt`.

Cuatro pruebas unitarias de política: estado inactivo permite liberar; motor ocupado bloquea; generación independiente bloquea aunque el motor de voz esté inactivo; al finalizar generación y reproducción vuelve a permitirse la liberación. Se añade además una prueba de integración en `VoiceLabUnitTest` que carga LLM/ASR/TTS, simula generación independiente, comprueba que `releaseLoadedModels()` no descarga el LLM y verifica que sí lo libera al terminar la generación.

**CI ejecutada en el head exacto `814a7b66aad7159e9b058d48e01e5a849d69a21b`: 761 pruebas, 0 fallos, 0 errores, 0 omitidas.** La suite incluye las cuatro pruebas de política y la regresión de integración.

### Auditoría de CI al iniciar esta actualización

- `main` `2688a1ce`: Unit/Robolectric, APK debug, R8/JNI y CodeQL completados con éxito.
- PR #198, head `404b4d7a`: quality, APK, CodeQL y checks aislados completados con éxito; sigue draft.
- PR #199, head `b7a778ba`: quality, APK, CodeQL y checks aislados completados con éxito; sigue draft y está apilado sobre #198.
- PR #200, head `e415643c`: quality, APK, CodeQL y checks aislados completados con éxito; sigue draft y está apilado sobre #199.
- La rama de esta actualización parte directamente de `main` para aislar el guard de ciclo de vida y no incorporar cambios de planificación/benchmark de los PR apilados.

### Resultado de CI y APK — head `814a7b66aad7159e9b058d48e01e5a849d69a21b`

- PR: [#201](https://github.com/UEPceo/ORION-Assistant/pull/201), draft, base `main` `2688a1ce6366e393296fb9d2a3caa7681b9e5891`.
- Quality: run `46837760764` correcto; Unit/Robolectric 761/761; R8 minificado y JNI correctos.
- APK debug: run `46837760815` correcto; artefacto `15583261346`, `ORION-debug-apk-stable-signing`, 95,734,641 bytes (ZIP).
- APK extraído: 98,177,648 bytes; SHA-256 `106b3846885246152b1b4a0d6032393e95be69bf2dbf21d46e92c9c31dfd5a5f`.
- Certificado debug: SHA-256 `9c487a49525156390a9d36c4f176dfd2d9a0bff9ae21d7e921309bfdc7fca665`.
- CodeQL: run `46837760759` correcto.
- Checks aislados: run `46837760791` correcto.
- Informe de pruebas: artefacto `15583447161`. Release minificado/R8/JNI: artefacto smoke `15583560609`.
- No se fusiona todavía. El APK es debug y no representa validación física.

### APK y validación física

No se atribuye a esta rama ningún APK hasta que su workflow compile y publique el artefacto del SHA final. El APK de `main` es independiente de este cambio.

Pendiente en Samsung SM-A176B: mantener un chat generando, enviar la aplicación a segundo plano y comprobar que el LLM no se descarga ni cancela; después completar diez turnos de voz, barge-in, segundo plano/primer plano, cierre y nueva llamada, exportando diagnóstico con eventos `PROCESS_EXIT`, `MEMORY` y etapas ASR → LLM → TTS → playback.

### Criterio de salida

CI completa verde en el head exacto, APK debug y R8/JNI correctos, revisión del diff sin cambios de UI y prueba física del ciclo de vida. No fusionar antes de esos criterios.
