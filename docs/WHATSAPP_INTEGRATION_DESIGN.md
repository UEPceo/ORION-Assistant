# Diseño de WhatsApp para ORION — fase inicial segura

## Objetivo
ORION podrá preparar un mensaje para un contacto y abrir la conversación de WhatsApp con el texto pre-rellenado. **El usuario sigue pulsando Enviar en WhatsApp.** No se promete envío automático ni se registra como enviado.

## Alcance MVP
1. **Destinatario:** Android Contact Picker (selección puntual, sin permiso global READ_CONTACTS cuando la API de picker esté disponible); alternativa: introducir número manual con código de país.
2. **Mensaje:** redactado por el usuario o propuesto por ORION; vista previa editable antes de salir de ORION.
3. **Confirmación:** confirmación contextual que incluya nombre/número y texto final (o resumen con opción de ver texto completo). Acción aprobada solo puede abrir ese destinatario + mensaje exactos.
4. **Abrir WhatsApp:** URI Click-to-Chat `https://wa.me/<numero>` con número internacional normalizado (solo dígitos; eliminar +, espacios, paréntesis, guiones; no eliminar prefijo país ni adivinarlo) y texto UTF-8 percent-encoded como parámetro `text`. ACTION_VIEW. Preferir WhatsApp; fallback a navegador o mostrar “WhatsApp no disponible”.
5. **Resultado:** estados explícitos: “borrador preparado”, “WhatsApp abierto”, “el usuario volvió a ORION”. Nunca inferir “enviado/entregado/leído”.

## Mensajes múltiples (fase 1.1)
- ORION puede construir una cola de mensajes con un contacto/destinatario por cada entrada.
- Mostrar y revisar toda la cola antes de salir.
- Abrir una conversación por mensaje, de forma secuencial; cada apertura requiere una acción del usuario. No auto-siguiente, no enviar ni repetir sin confirmación.
- Si el usuario cancela, conservar la cola en estado pendiente (sin reabrir automáticamente). Evitar persistir contenido privado si no es necesario; si se persiste, cifrado y opción de eliminar.

## Arquitectura
- Módulo `WhatsAppDraftComposer`: normalización/validación del teléfono, creación de URI, encoding y rechazo de números inválidos. Sin intents ni permisos; testeable.
- Módulo Android `WhatsAppContactPicker`: intent de selección puntual, devuelve solo nombre/número que el usuario eligió.
- Connector `ANDROID_WHATSAPP` con operaciones allowlist: `prepare_message`, `open_chat_draft`. No incluir `send_message` en la lista de operaciones.
- Router determinista: frases explícitas como “prepara un WhatsApp para [contacto] diciendo [texto]”; ante destinatario o texto ambiguo, preguntar. No permitir que el modelo elija un contacto por parecido sin desambiguación.
- Gate: abrir chat es efecto externo, exige confirmación por acción exacta y token de confirmación de un solo uso.
- UI: editor, destinatario visible, vista previa, botón “Abrir WhatsApp”, cancelar. No usar texto de mensaje en logs/diagnóstico.

## Seguridad / privacidad
- No solicitar READ_CONTACTS si el picker del sistema satisface la función.
- No guardar agenda ni construir índice de contactos.
- Validar y codificar URI; no concatenar texto sin percent-encoding.
- Evitar números y mensajes en logs, analytics, crash reports o prompts de diagnóstico.
- Confirmación final previa a abrir el intent. Confirmar no equivale a enviar.
- No usar Accessibility Service, automatización de clicks, scraping, APIs no oficiales o técnicas para eludir controles de WhatsApp.
- No programar envío en segundo plano.

## Pruebas de aceptación
- Números: +34, +351 y otros prefijos; formato con espacios/guiones; número vacío, letras, longitud imposible, prefijo ausente sin inferir.
- Texto: tildes, emoji, saltos de línea, &, #, ?, %, URL; URI parseada conserva texto exacto.
- Contact Picker: cancelación, contacto sin teléfono, múltiples números (pedir elección), contacto seleccionado.
- Seguridad: no conectado/no app instalada; intent resuelve fallback; confirmación caducada; confirmación para acción distinta rechazada; cancelación no abre nada.
- Estado: apertura de WhatsApp nunca devuelve “enviado”; cola no auto-envía ni auto-abre siguiente.
- Router: no confundir “habla de WhatsApp” con intención de enviar; destinatario/texto deben ser explícitos o aclarados.

## Orden de implementación recomendado
A. Composer puro + tests unitarios.
B. Picker de contacto + fallback manual + UI de vista previa.
C. Conector y gate/confirmación integrado con dispatcher y router.
D. Cola multi-mensaje, solo tras estabilidad del MVP.
E. Pruebas instrumentadas en dispositivo con WhatsApp instalado y sin instalar.

## Decisión pendiente de producto
WhatsApp personal/Business se abre mediante app del usuario. Para envío programático legítimo a escala, sería otra integración separada con WhatsApp Business Platform, configuración empresarial, permisos y políticas; no forma parte del MVP Android personal.
