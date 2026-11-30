package com.orion.voicelab.brain
import java.util.Locale
object PlanningPromptComposer {
 fun isMultiStepRequest(text:String):Boolean {
  val v=text.lowercase(Locale.ROOT)
  val terms=listOf("planifica","haz un plan","crea un plan","prepara un plan","plan de trabajo","desglosa","organiza los pasos","paso a paso","de principio a fin","hasta terminar","resuelve de principio a fin","automatiza","encárgate de","encargate de","prepara y","investiga y","compara y","implementa y prueba")
  return terms.any(v::contains)||Regex("\\b(primer[oa]|después|luego|finalmente)\\b").containsMatchIn(v)
 }
 fun compose(userText:String, registry: com.orion.voicelab.connectors.ConnectorRegistry? = null):String {
  if(!isMultiStepRequest(userText))return ""
  val currentTools = registry?.let { ToolCapabilityCatalog.synchronizedWith(it) } ?: ToolCapabilityCatalog.tools
  val available = currentTools.filter { (it.availability == ToolAvailability.OPERATIONAL || it.availability == ToolAvailability.PARTIAL) && it.operations.isNotEmpty() }
   .joinToString("; ") { "${it.name}: ${it.availability} (${it.limitation})" }.take(700)
  return """MODO DE PLANIFICACIÓN MULTIPASO:
- Descompón el objetivo en pasos pequeños, ordenados y verificables.
- Indica dependencias, resultado esperado y riesgo de cada paso.
- Separa lectura/investigación de escrituras y acciones externas.
- Nunca declares ejecutado un paso sin éxito verificable de la herramienta.
- No inventes disponibilidad: si no existe ejecutor, entrega el plan y declara que no se ha ejecutado. Solo propone operaciones incluidas en el catálogo sincronizado con el registro activo; no inventes alias ni operaciones futuras.
- Las salidas pueden encadenarse como ${'$'}{stepId.output} o ${'$'}{stepId.summary}; declara siempre ese paso en dependsOn. Solo se resuelven salidas de pasos SUCCEEDED.
- Para tareas, notas y recordatorios locales, usa LOCAL_CREATE_TASK, LOCAL_CREATE_NOTE o LOCAL_CREATE_REMINDER; estos pasos no necesitan red, pero sí confirmación contextual antes de guardar.
- LOCAL_CREATE_TASK: connectorArguments {title, description?, notes?, category?, priority?}. LOCAL_CREATE_NOTE: {title?, content, category?}. LOCAL_CREATE_REMINDER: {title, reminderAtMs (epoch milliseconds futuro), description?, notes?, category?, priority?}.
- Ejecuta primero los pasos de lectura necesarios; el plan se pausará antes de una escritura no autorizada para mostrar sus entradas ya resueltas y pedir confirmación contextual. No autorices ni ejecutes el paso de escritura hasta que el usuario revise esa vista.
- Las escrituras locales y externas deben tener risk MEDIUM o superior y requiresApproval=true. No incluyas secretos ni credenciales.
- PescaIA Surfcasting: usa connectorId=PESCAIA con CONNECTOR_READ/CONNECTOR_WRITE. CONNECTOR_READ admite search_public, inspect y scroll. inspect admite paginación con offset (0-500), limit (1-100), text_offset (0-12000) y text_limit (1-4000) para recorrer controles y texto sin truncarlos. CONNECTOR_WRITE admite click, fill, select y submit. Para planes estáticos, especifica target con la etiqueta visible exacta del control; el conector inspecciona el DOM actual y solo actúa si encuentra una coincidencia única. Si ya tienes un node_id de una inspección actual, puedes añadirlo junto con page_version y target para verificar que sigue siendo el mismo control. fill/select incluyen value; select acepta la etiqueta o el value de una opción. scroll admite value en píxeles. Si la etiqueta es ambigua, pide aclaración en vez de adivinar.
- Toda operación click/fill/select/submit debe ser CONNECTOR_WRITE, risk HIGH y requiresApproval=true; la aprobación debe mostrar el control y el valor que se va a introducir. submit requiere un node_id de formulario o botón de envío. Contraseñas, archivos y campos ocultos solo pueden ser completados manualmente por el usuario. No ejecutes acciones en enlaces externos; solo navegación HTTPS dentro de pescaisurfcasting.company.
- Pide confirmación específica antes de enviar, publicar, llamar, comprar, borrar o modificar servicios externos.
- Si falla un paso, bloquea sus dependientes y explica cómo reanudar.
Herramientas registradas y límites reales: $available
Solicitud: ${userText.take(1200)}"""
 }
}
