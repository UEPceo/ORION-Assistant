package com.orion.voicelab.brain

import com.orion.voicelab.connectors.ConnectorCatalog
import com.orion.voicelab.connectors.ConnectorCapability
import com.orion.voicelab.connectors.ConnectorId
import com.orion.voicelab.connectors.ConnectorRegistry
import com.orion.voicelab.connectors.ConnectorDescriptor
import com.orion.voicelab.connectors.ConnectorConnectionState
import com.orion.voicelab.connectors.ConnectorAction
import com.orion.voicelab.connectors.ConnectorResult
import com.orion.voicelab.connectors.OrionConnector
import org.junit.Assert.*
import org.junit.Test
class ToolCapabilityCatalogTest {
 @Test fun unavailableSandboxIsNeverPresentedAsOperational() {
  assertEquals(ToolAvailability.NOT_IMPLEMENTED,ToolCapabilityCatalog.find("code-sandbox")?.availability)
 }
 @Test fun browserLimitationsAreExplicit() {
  val browser=ToolCapabilityCatalog.find("browser")!!
  assertEquals(ToolAvailability.PARTIAL,browser.availability)
  assertTrue(browser.limitation.contains("PDF"))
 }

 @Test fun githubCatalogListsOnlyImplementedOperations() {
  val github=ToolCapabilityCatalog.find("github")!!
  assertTrue(github.operations.containsAll(setOf(
   "list_repositories","list_issues","get_issue","list_commits","list_workflow_runs",
   "list_files","get_file","create_branch","commit_changes","create_pull_request"
  )))
  assertFalse(github.operations.contains("get_repository"))
  assertEquals(ToolAvailability.PARTIAL,github.availability)
  assertEquals(ToolRisk.EXTERNAL_SIDE_EFFECT,github.risk)
 }
 @Test fun gmailDoesNotAdvertiseDraftCreationWithoutAWriteProvider() {
  val gmail=ToolCapabilityCatalog.find("gmail")!!
  assertEquals(ToolRisk.READ_ONLY,gmail.risk)
  assertEquals(setOf("search_messages","get_message"),gmail.operations)
  assertTrue(gmail.limitation.contains("gmail.readonly"))
 }
 @Test fun calendarSeparatesPlannerOperationsFromReviewedUiHandoff() {
  val calendar=ToolCapabilityCatalog.find("calendar")!!
  assertEquals(ToolRisk.READ_ONLY,calendar.risk)
  assertEquals(setOf("read_events"),calendar.operations)
  assertTrue(calendar.limitation.contains("ACTION_INSERT"))
  assertFalse(calendar.operations.contains("create_event"))
 }
 @Test fun providerDescriptorsMatchRegisteredOperations() {
  val gmail=ConnectorCatalog.planned.single { it.id == ConnectorId.GMAIL }
  assertEquals(setOf(ConnectorCapability.SEARCH,ConnectorCapability.READ),gmail.capabilities)
  val github=ConnectorCatalog.planned.single { it.id == ConnectorId.GITHUB }
  assertFalse(github.capabilities.contains(ConnectorCapability.COMMENT))
  val calendar=ConnectorCatalog.planned.single { it.id == ConnectorId.ANDROID_CALENDAR }
  assertTrue(calendar.capabilities.containsAll(setOf(ConnectorCapability.READ,ConnectorCapability.CREATE)))
 }

 @Test fun liveToolCatalogUsesOnlyRegisteredProviderOperations() {
  val gmail = object : OrionConnector {
   override val descriptor = ConnectorDescriptor(
    id = ConnectorId.GMAIL,
    displayName = "Gmail",
    description = "Lectura limitada",
    capabilities = setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ),
    isImplemented = true,
    operations = setOf("search_messages", "get_message", "read_latest_message", "create_draft")
   )
   override suspend fun connectionState() = ConnectorConnectionState.CONNECTED
   override suspend fun execute(action: ConnectorAction) = ConnectorResult.Failure("test", false)
  }
  val synchronized = ToolCapabilityCatalog.synchronizedWith(ConnectorRegistry(listOf(gmail)))
  val liveGmail = synchronized.single { it.id == "gmail" }
  assertEquals(setOf("search_messages", "get_message", "read_latest_message"), liveGmail.operations)
  assertFalse(liveGmail.operations.contains("create_draft"))
  assertEquals(ToolAvailability.PARTIAL, liveGmail.availability)
 }

 @Test fun missingProviderCannotLeavePlannerOperationsAvailable() {
  val synchronized = ToolCapabilityCatalog.synchronizedWith(ConnectorRegistry())
  val gmail = synchronized.single { it.id == "gmail" }
  assertTrue(gmail.operations.isEmpty())
  assertEquals(ToolAvailability.NOT_IMPLEMENTED, gmail.availability)
 }

 @Test fun multimediaIsNotReportedOperationalWithoutAValidatedProvider() {
  val media=ToolCapabilityCatalog.find("media-generation")!!
  assertEquals(ToolAvailability.REQUIRES_CONFIGURATION,media.availability)
  assertTrue(media.limitation.contains("endpoint"))
 }
 @Test fun knowledgeLearningIsExplicitAndNotModelTraining() {
  val learning=ToolCapabilityCatalog.find("knowledge-learning")!!
  assertEquals(ToolAvailability.PARTIAL,learning.availability)
  assertTrue(learning.limitation.contains("No reentrena"))
 }
 @Test fun pescaiaAdvertisesPlannerBackedDomOperationsAndLimits() {
  val pescaia=ToolCapabilityCatalog.find("pescaia")!!
  assertTrue(pescaia.operations.containsAll(setOf("inspect","click","fill","select","submit","scroll")))
  assertEquals(ToolAvailability.PARTIAL,pescaia.availability)
  assertTrue(pescaia.limitation.contains("confirmación"))
  assertTrue(pescaia.limitation.contains("Credenciales"))
 }
 @Test fun autonomousSelfModificationIsExplicitlyUnsupported() {
  val autonomy=ToolCapabilityCatalog.find("autonomous-self-modification")!!
  assertEquals(ToolAvailability.NOT_IMPLEMENTED,autonomy.availability)
  assertTrue(autonomy.limitation.contains("No se reprograma"))
 }

}
