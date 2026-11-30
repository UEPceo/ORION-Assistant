package com.orion.voicelab.brain
enum class ToolRisk { READ_ONLY, REVERSIBLE_WRITE, EXTERNAL_SIDE_EFFECT, DESTRUCTIVE }
enum class ToolAvailability { OPERATIONAL, PARTIAL, REQUIRES_CONFIGURATION, NOT_IMPLEMENTED }
data class ToolCapability(val id:String,val name:String,val operations:Set<String>,val risk:ToolRisk,val availability:ToolAvailability,val limitation:String)
object ToolCapabilityCatalog {
 val tools=listOf(
  ToolCapability("gmail","Gmail",emptySet(),ToolRisk.READ_ONLY,ToolAvailability.NOT_IMPLEMENTED,"No se anuncia sin sincronizar con el provider Gmail registrado."),
  ToolCapability("github","GitHub",emptySet(),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.NOT_IMPLEMENTED,"No se anuncian operaciones hasta sincronizar con el provider GitHub registrado."),
  ToolCapability("google-maps","Google Maps",emptySet(),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.NOT_IMPLEMENTED,"No se anuncian operaciones hasta sincronizar con el provider Maps registrado."),
  ToolCapability("pescaia","PescaIA Surfcasting",emptySet(),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.NOT_IMPLEMENTED,"No se anuncian operaciones hasta sincronizar con el provider PescaIA registrado."),
  ToolCapability("social-publishing","Publicación en redes",emptySet(),ToolRisk.EXTERNAL_SIDE_EFFECT,ToolAvailability.NOT_IMPLEMENTED,"No se anuncian operaciones hasta sincronizar con los providers sociales registrados."),
  ToolCapability("calendar","Calendario Android",emptySet(),ToolRisk.READ_ONLY,ToolAvailability.PARTIAL,"La consulta de agenda y la preparación de eventos están disponibles solo desde la UI con permiso explícito. El alta usa ACTION_INSERT para revisión del usuario; no existe operación de calendario invocable por el planificador."),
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
   val connectorIds = when (capability.id) {
    "gmail" -> listOf(com.orion.voicelab.connectors.ConnectorId.GMAIL)
    "github" -> listOf(com.orion.voicelab.connectors.ConnectorId.GITHUB)
    "google-maps" -> listOf(com.orion.voicelab.connectors.ConnectorId.GOOGLE_MAPS)
    "pescaia" -> listOf(com.orion.voicelab.connectors.ConnectorId.PESCAIA)
    "social-publishing" -> listOf(
     com.orion.voicelab.connectors.ConnectorId.INSTAGRAM,
     com.orion.voicelab.connectors.ConnectorId.TIKTOK,
     com.orion.voicelab.connectors.ConnectorId.YOUTUBE,
     com.orion.voicelab.connectors.ConnectorId.FACEBOOK
    )
    else -> emptyList()
   }
   if (connectorIds.isEmpty()) capability
   else {
    val providers = connectorIds.mapNotNull { id -> registry.get(id)?.descriptor }
     .filter { it.isImplemented }
    val providerOperations = providers.flatMap { descriptor ->
     val id = descriptor.id
     descriptor.operations.intersect(com.orion.voicelab.connectors.ConnectorActionGate.knownOperations(id))
    }.toSet()
    val missingProviders = connectorIds.size - providers.size
    val allDeclaredOperations = providers.flatMap { it.operations }.toSet()
    capability.copy(
     operations = providerOperations,
     availability = when {
      providers.isEmpty() || providerOperations.isEmpty() -> ToolAvailability.NOT_IMPLEMENTED
      missingProviders > 0 || providerOperations.size != allDeclaredOperations.size -> ToolAvailability.PARTIAL
      else -> ToolAvailability.PARTIAL
     },
     limitation = providers.joinToString(" · ") { it.description } +
      " Operaciones registradas y autorizadas: " +
      providerOperations.sorted().joinToString(", ").ifBlank { "ninguna" } +
      if (missingProviders > 0 || providerOperations.size != allDeclaredOperations.size) {
       " (algunos providers u operaciones no están registrados/autorizados)."
      } else ""
    )
   }
  }

 fun find(id:String):ToolCapability?=tools.firstOrNull{it.id==id}
}
