# ORION — Protocolo de validación física

**Estado global: PENDIENTE.** Este documento es un protocolo de ejecución, no evidencia de que las pruebas se hayan realizado. CI verde, Robolectric o una prueba instrumentada no sustituyen la validación física.

## Dispositivo de referencia y trazabilidad

- Objetivo primario: Samsung Galaxy A17 5G (SM-A176B), si está disponible.
- Si se usa otro dispositivo: registrar fabricante, modelo exacto, SoC, RAM, Android/One UI y parche de seguridad.
- Versión ORION / versionCode:
- SHA del commit instalado:
- SHA-256 del APK:
- Fecha y zona horaria:
- Tipo de instalación: limpia / actualización:
- Espacio libre inicial:
- Estado de batería y temperatura inicial:

## Etiquetas de evidencia

- **Código inspeccionado:** comportamiento presente en el código; no prueba ejecución.
- **CI verificado:** el SHA exacto superó los tests/workflows indicados; no prueba hardware real.
- **Verificado en dispositivo:** escenario ejecutado en el modelo y build registrados, con pasos, resultado y evidencia reproducible.
- **Heurístico:** indicio, estimación o inferencia aún no confirmada.
- **Preparación UI:** ORION prepara una acción y transfiere el control a una pantalla externa para que el usuario la revise.
- **Requiere confirmación:** acción ejecutable con aprobación contextual y específica.
- **No implementado:** no debe presentarse como disponible.

No elevar una capacidad a «verificado en dispositivo» sin rellenar modelo, build/SHA, pasos, resultado y evidencia. Una prueba fallida debe conservarse como fallo, no convertirse en «parcialmente verificada» sin describir el límite.

## Pruebas automatizadas Android

Conectar el teléfono, autorizar depuración USB y ejecutar:

```bash
./gradlew :app:connectedDebugAndroidTest
```

La suite `DeviceRuntimeValidationTest` comprueba:
1. Room usa SQLCipher: `PRAGMA cipher_version` devuelve versión y la cabecera de la base no es SQLite en claro.
2. El encoder ONNX se inicializa y ejecuta inferencia real. Si el modelo opcional no está instalado, la prueba se marca como omitida, no como superada.
3. Los embeddings tienen dimensión 512, norma unitaria aproximada y el pasaje relevante obtiene mayor similitud que un distractor.
4. El sistema informa la clase de memoria Android y el heap disponible sin asumir una gama mínima.

La migración SQLCipher desde la base antigua en claro tiene además una prueba instrumentada independiente que verifica preservación de filas y `user_version`.

## Checklist físico obligatorio

### A. Instalación limpia y primer arranque

- [ ] Desinstalar versión anterior o usar perfil limpio; confirmar previamente qué datos de prueba se perderán.
- [ ] Instalar APK asociado al SHA anotado.
- [ ] Abrir ORION sin conceder permisos no solicitados.
- [ ] Confirmar que la interfaz abre, no hay crash y el informe diagnóstico puede generarse.
- [ ] Registrar tiempo hasta pantalla operativa, PSS/RAM y espacio ocupado.
- [ ] Confirmar que los modelos ausentes se detectan y la descarga inicial se inicia automáticamente.

### B. Descarga, reanudación e interrupciones de red

- [ ] Descargar ASR, TTS y LLM desde una instalación sin modelos.
- [ ] Verificar progreso, tamaño descargado y estado de cada componente.
- [ ] Interrumpir la red durante una descarga; comprobar que ORION informa del fallo sin bloquear la interfaz.
- [ ] Restaurar red y reanudar; comprobar que no se reinicia innecesariamente desde cero.
- [ ] Pausar/cancelar si la UI lo permite; confirmar que no se activa un archivo parcial.
- [ ] Repetir con cambio Wi-Fi ↔ datos móviles.
- [ ] Confirmar integridad final y que un artefacto incompleto/corrupto no se marca como instalado.
- [ ] Reiniciar el teléfono y confirmar que los modelos válidos siguen disponibles offline.

### C. Voz: diez turnos consecutivos

Realizar al menos diez turnos de usuario y respuesta de ORION en la misma sesión, sin reiniciar la app.

- [ ] ASR: transcripción correcta y latencia registrada en cada turno.
- [ ] LLM: respuesta no vacía, sin cancelación espontánea y con TTFT/tokens por segundo registrados cuando estén disponibles.
- [ ] TTS: síntesis y reproducción audibles, sin cortes, solapamientos ni silencio tras una respuesta válida.
- [ ] Confirmar correlación entre cada turno y sus etapas de diagnóstico.
- [ ] Hablar mientras ORION está pensando: la generación debe continuar; no debe interpretarse como barge-in.
- [ ] Interrumpir mientras ORION está hablando: comprobar barge-in, parada de audio y vuelta a escucha.
- [ ] Repetir con ruido ambiente moderado y auriculares, si están disponibles.
- [ ] Registrar latencia ASR, LLM (TTFT y total), TTS, tiempo de primera muestra PCM, PSS pico y RAM disponible.
- [ ] Repetir una conversación larga y comprobar que la presión de memoria no provoca cierre ni pérdida de sesión.

### D. Permisos contextuales

Conceder cada permiso solo al probar la capacidad correspondiente.

- [ ] Micrófono: denegado inicialmente, denegación permanente y concesión posterior; ORION debe explicar el estado y recuperarse.
- [ ] Notificaciones: probar Android 13+ con permiso concedido y denegado; documentar comportamiento de recordatorios.
- [ ] Calendario: probar lectura con permiso y sin permiso. El alta debe abrir la UI del calendario para revisión; no marcarla como escritura directa de ORION.
- [ ] Teléfono: probar disponibilidad y denegación de READ_PHONE_STATE / CALL_PHONE según corresponda; nunca iniciar una llamada sin acción y confirmación del usuario.
- [ ] Volver desde Ajustes del sistema tras cambiar permisos; confirmar que ORION refresca el estado sin reinicio forzado.

### E. Alarmas, recordatorios y Doze

- [ ] Crear recordatorio de prueba con hora próxima y confirmar que aparece en la lista de tareas.
- [ ] Confirmar tipo de programación usado (exacta/inexacta) y si Android exige permiso de alarmas exactas.
- [ ] Con pantalla apagada, dejar el teléfono en reposo hasta después de la hora programada.
- [ ] Repetir con ahorro de batería y Doze; registrar retraso real frente a la hora solicitada.
- [ ] Reiniciar el teléfono y comprobar reconciliación/reprogramación de recordatorios pendientes.
- [ ] Denegar notificaciones y comprobar que ORION no afirma que la notificación se entregó.
- [ ] Cancelar y completar recordatorios; comprobar que no quedan alarmas huérfanas.

### F. Diagnóstico y privacidad de exportación

- [ ] Exportar el informe al almacenamiento elegido explícitamente por el usuario.
- [ ] Confirmar que contiene versión, dispositivo, estados de modelos, métricas y eventos técnicos útiles.
- [ ] Confirmar que no contiene transcripciones, audio, nombres/números de contactos, API keys, bearer tokens, session tokens, JWT, contraseñas ni mensajes libres de excepciones.
- [ ] Verificar que Fish Audio y Social Broker no exponen credenciales en el informe, incluso tras forzar un error de red/autenticación.
- [ ] Confirmar que los errores conservan tipo/clase y origen técnico sin incluir el mensaje privado.
- [ ] Compartir el informe solo tras inspección; eliminar el archivo de prueba cuando ya no sea necesario.

## Registro de ejecución

Para cada bloque, completar:

| Campo | Resultado |
|---|---|
| Fecha/hora | Pendiente |
| Modelo y Android | Pendiente |
| Build / SHA | Pendiente |
| Escenarios completados | 0 |
| Escenarios fallidos | 0 |
| Evidencia adjunta (informe, captura o vídeo) | Ninguna |
| Incidencias y pasos de reproducción | Pendiente |
| Estado | NO EJECUTADO |

## Matriz manual adicional

- [ ] Actualización desde versión con Room sin cifrar: comprobar conversión y conservación de conversaciones, tareas, memoria y planes.
- [ ] Cierre forzado durante la conversión: confirmar recuperación desde respaldo/temporal sin borrar el original.
- [ ] Gama baja: medir pico PSS, memoria libre, latencia ASR/LLM/TTS y comportamiento térmico en conversación larga.
- [ ] Recuperación: medir Recall@k/MRR con consultas de referencia por dominio; comparar búsqueda léxica, semántica dispersa y ONNX.
- [ ] Encoder ONNX: medir latencia de inicialización, primer embedding, embeddings sucesivos, RAM y estabilidad tras presión de memoria.
- [ ] ComfyUI: verificar endpoint real, workflow de imagen/vídeo, modelo disponible, subida de referencia, cancelación, timeout y descarga de salida.
- [ ] Desconexión de red/proveedor: la capacidad debe pasar a no disponible y no anunciar una generación completada.

## Criterio de aceptación

La validación global solo se aprueba si A–F están ejecutados, los diez turnos consecutivos pasan, la descarga se recupera tras interrupción de red, los recordatorios se comportan dentro de las restricciones de Android y el informe exportado supera la revisión de privacidad. Los fallos deben quedar abiertos con reproducción y severidad.

- Una prueba omitida por falta del modelo no es un éxito.
- Un smoke test de inferencia demuestra que el encoder carga y produce un vector válido; no demuestra que la recuperación semántica sea buena.
- Un ranking de dos frases es una comprobación básica, no un benchmark editorial.
- El estado del dispositivo debe registrarse con modelo, Android, ABI, RAM, versión ORION, commit, resultado y duración.
- No usar «verificado en dispositivo» para escenarios no probados en el dispositivo y SHA registrados.
