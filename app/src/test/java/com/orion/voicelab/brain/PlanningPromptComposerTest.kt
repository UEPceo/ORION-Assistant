package com.orion.voicelab.brain

import com.orion.voicelab.connectors.ConnectorAction
import com.orion.voicelab.connectors.ConnectorCapability
import com.orion.voicelab.connectors.ConnectorConnectionState
import com.orion.voicelab.connectors.ConnectorDescriptor
import com.orion.voicelab.connectors.ConnectorId
import com.orion.voicelab.connectors.ConnectorRegistry
import com.orion.voicelab.connectors.ConnectorResult
import com.orion.voicelab.connectors.OrionConnector
import org.junit.Assert.*
import org.junit.Test
class PlanningPromptComposerTest {
 @Test fun recognizesMultiStepIntentAndAddsExecutionSafeguards() {
  val prompt=PlanningPromptComposer.compose("Investiga y compara tres opciones y prepara un informe")
  assertTrue(prompt.contains("MODO DE PLANIFICACIÓN"))
  assertTrue(prompt.contains("éxito verificable"))
  assertTrue(prompt.contains("confirmación específica"))
  assertFalse(prompt.contains("Gmail"))
  assertFalse(prompt.contains("Entorno de programación aislado"))
 }
 @Test fun pescaiaPlannerDoesNotAdvertiseUnregisteredProviderOperations() {
  val prompt=PlanningPromptComposer.compose("Planifica una actualización en PescaIA")
  assertTrue(prompt.contains("no hay un provider"))
  assertFalse(prompt.contains("CONNECTOR_WRITE admite"))
  assertFalse(prompt.contains("connectorId=PESCAIA"))
 }

 @Test fun pescaiaPlannerReceivesTheGuardedDomActionContractOnlyWhenRegistered() {
  val provider = object : OrionConnector {
   override val descriptor = ConnectorDescriptor(
    id = ConnectorId.PESCAIA,
    displayName = "PescaIA",
    description = "Public web and DOM session",
    capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ, ConnectorCapability.CREATE, ConnectorCapability.UPDATE),
    isImplemented = true,
    operations = setOf("search_public", "inspect", "scroll", "click", "fill", "select", "submit")
   )
   override suspend fun connectionState() = ConnectorConnectionState.CONNECTED
   override suspend fun execute(action: ConnectorAction) = ConnectorResult.Failure("test", false)
  }
  val prompt=PlanningPromptComposer.compose(
   "Planifica una actualización en PescaIA",
   ConnectorRegistry(listOf(provider))
  )
  assertTrue(prompt.contains("page_version"))
  assertTrue(prompt.contains("CONNECTOR_WRITE"))
  assertTrue(prompt.contains("Contraseñas"))
 }
 @Test fun recognizesPracticalDailyAndBusinessOptimizationRequests() {
  assertTrue(PlanningPromptComposer.isMultiStepRequest("Organiza mi semana y prioriza las tareas"))
  assertTrue(PlanningPromptComposer.isMultiStepRequest("Prepara la reunión con el cliente y el seguimiento comercial"))
  assertTrue(PlanningPromptComposer.isMultiStepRequest("Analiza las ventas y prepara un informe ejecutivo"))
  assertTrue(PlanningPromptComposer.compose("Optimiza mi trabajo diario").contains("impacto"))
 }

 @Test fun ordinaryQuestionDoesNotForcePlanningMode() {
  assertEquals("",PlanningPromptComposer.compose("Qué es Kotlin"))
  assertEquals("",PlanningPromptComposer.compose("¿Qué tiempo hace hoy?"))
  assertTrue(PlanningPromptComposer.isMultiStepRequest("Haz un plan de trabajo para migrar el proyecto"))
 }
}
