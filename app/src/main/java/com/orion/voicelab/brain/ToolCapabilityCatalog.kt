package com.orion.voicelab.brain
enum class ToolRisk { READ_ONLY, REVERSIBLE_WRITE, EXTERNAL_SIDE_EFFECT, DESTRUCTIVE }
enum class ToolAvailability { OPERATIONAL, PARTIAL, REQUIRES_CONFIGURATION, NOT_IMPLEMENTED }
data class ToolCapability(val id:String,val name:String,val operations:Set<String>,val risk:ToolRisk,val availability:ToolAvailability,val limitation:String)
object ToolCapabilityCatalog {
 val tools=listOf(
  ToolCapability("gmail","Gmail",setOf("search_messages","get_message"),ToolRisk.READ_ONLY,ToolAvailability.PARTIAL,"El provider registrado usa el scope gmail.readonly y solo implementa búsqueda/lectura; no crea borradores ni envía mensajes."),
  ToolCapability("github","GitHub",setOf("list_repositories","list_issues","get_issue","list_commits","list_workflow_runs","list_files","get_file","create_branch","commit_changes","create_pull_request"),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.PARTIAL,"Lectura, workspace de archivos seleccionados, generación JSON y escritura con aprobación exacta; falta UI integrada, reparación iterativa y runner universal."),
  ToolCapability("google-maps","Google Maps",setOf("search_place","navigate"),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.PARTIAL,"Abre intents del sistema; navegación requiere acción del usuario."),
  ToolCapability("pescaia","PescaIA Surfcasting",setOf("search_public","inspect","click","fill","select","submit","scroll"),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.PARTIAL,"Consulta pública y control DOM de la sesión WebView activa. Requiere inspección previa; escrituras y envíos pasan por confirmación. Credenciales y cargas de archivos son manuales; APIs privadas aún no integradas."),
  ToolCapability("calendar","Calendario Android",setOf("read_events"),ToolRisk.READ_ONLY,ToolAvailability.PARTIAL,"La agenda se consulta con permiso explícito. El alta solo se prepara desde la UI mediante ACTION_INSERT para revisión del usuario; no existe create_event invocable por el planificador."),
  ToolCapability("local-files","Archivos locales",setOf("read","create_draft"),ToolRisk.REVERSIBLE_WRITE,ToolAvailability.REQUIRES_CONFIGURATION,"Falta flujo general de documentos con selector y permisos."),
  ToolCapability("code-sandbox","Entorno de programación aislado",setOf("inspect","edit","build","test"),ToolRisk.REVERSIBLE_WRITE,ToolAvailability.NOT_IMPLEMENTED,"No hay sandbox de ejecución integrado en Android."),
  ToolCapability("browser","Navegador de investigación",setOf("search","open","extract","cite"),ToolRisk.READ_ONLY,ToolAvailability.PARTIAL,"Recuperación web HTML acotada; no es navegador completo ni procesa bien contenido dinámico/PDF."),
  ToolCapability("media-generation","Generación multimedia",setOf("generate_image","generate_video"),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.REQUIRES_CONFIGURATION,"Adaptadores ComfyUI disponibles en código, pero no hay endpoint/workflow registrado por defecto; exige prueba de conexión, workflow válido y consentimiento antes de transmitir prompts o archivos."),
  ToolCapability("knowledge-learning","Captura y revisión de conocimiento",setOf("capture_source","quarantine_candidate","review_candidate","publish_candidate"),ToolRisk.REVERSIBLE_WRITE,ToolAvailability.PARTIAL,"Solo mediante orden explícita; cuarentena y revisión humana; publicación condicionada por regresión. No reentrena pesos ni aprende automáticamente de conversaciones."),
  ToolCapability("autonomous-self-modification","Auto-modificación autónoma",setOf("train_model_weights","modify_own_source","change_safety_policy","self_publish"),ToolRisk.DESTRUCTIVE,ToolAvailability.NOT_IMPLEMENTED,"No implementado. No se reprograma ni se reentrena ORION ni cambia sus políticas por iniciativa propia.")
 )

 /** Reconciles connector-facing tools with the live provider registry. Missing providers expose no operations. */
 fun synchronizedWith(registry: com.orion.voicelab.connectors.ConnectorRegistry): List<ToolCapability> =
  tools.map { capability ->
   val connectorId = when (capability.id) {
    "gmail" -> com.orion.voicelab.connectors.ConnectorId.GMAIL
    "github" -> com.orion.voicelab.connectors.ConnectorId.GITHUB
    "google-maps" -> com.orion.voicelab.connectors.ConnectorId.GOOGLE_MAPS
    "pescaia" -> com.orion.voicelab.connectors.ConnectorId.PESCAIA
    else -> null
   }
   if (connectorId == null) capability
   else {
    val provider = registry.get(connectorId)?.descriptor
    if (provider == null || !provider.isImplemented) {
     capability.copy(
      operations = emptySet(),
      availability = ToolAvailability.NOT_IMPLEMENTED,
      limitation = "No hay un proveedor registrado y ejecutable en esta sesión."
     )
    } else {
     val registeredOperations = provider.operations.intersect(
      com.orion.voicelab.connectors.ConnectorActionGate.knownOperations(connectorId)
     )
     capability.copy(
      operations = registeredOperations,
      availability = if (registeredOperations.isEmpty()) ToolAvailability.NOT_IMPLEMENTED else ToolAvailability.PARTIAL,
      limitation = provider.description + " Operaciones registradas: " +
       registeredOperations.sorted().joinToString(", ").ifBlank { "ninguna" } +
       if (registeredOperations.size != provider.operations.size) " (se han excluido operaciones sin autorización explícita)." else ""
     )
    }
   }
  }

 fun find(id:String):ToolCapability?=tools.firstOrNull{it.id==id}
}
