package com.orion.voicelab.brain

import com.orion.voicelab.connectors.ConnectorAction
import com.orion.voicelab.connectors.ConnectorCapability
import com.orion.voicelab.connectors.ConnectorCatalog
import com.orion.voicelab.connectors.ConnectorConnectionState
import com.orion.voicelab.connectors.ConnectorDescriptor
import com.orion.voicelab.connectors.ConnectorId
import com.orion.voicelab.connectors.ConnectorRegistry
import com.orion.voicelab.connectors.ConnectorResult
import com.orion.voicelab.connectors.OrionConnector
import org.junit.Assert.*
import org.junit.Test

class ToolCapabilityCatalogTest {
    private fun provider(
        id: ConnectorId,
        operations: Set<String>,
        capabilities: Set<ConnectorCapability> = setOf(ConnectorCapability.READ)
    ) = object : OrionConnector {
        override val descriptor = ConnectorDescriptor(
            id = id,
            displayName = id.name,
            description = "Provider de prueba",
            capabilities = capabilities,
            isImplemented = true,
            operations = operations
        )
        override suspend fun connectionState() = ConnectorConnectionState.CONNECTED
        override suspend fun execute(action: ConnectorAction) =
            ConnectorResult.Failure("test", retryable = false)
    }

    @Test
    fun connectorToolsAreNotAdvertisedBeforeLiveRegistrySynchronization() {
        listOf("gmail", "github", "google-maps", "pescaia", "social-publishing").forEach { id ->
            val tool = ToolCapabilityCatalog.find(id)!!
            assertTrue(tool.operations.isEmpty())
            assertEquals(ToolAvailability.NOT_IMPLEMENTED, tool.availability)
        }
    }

    @Test
    fun liveGmailCatalogContainsOnlyRegisteredAndAuthorizedReadOperations() {
        val gmail = provider(
            ConnectorId.GMAIL,
            setOf("search_messages", "get_message", "read_latest_message", "create_draft", "send_message"),
            setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ)
        )
        val live = ToolCapabilityCatalog.synchronizedWith(ConnectorRegistry(listOf(gmail)))
            .single { it.id == "gmail" }

        assertEquals(setOf("search_messages", "get_message", "read_latest_message"), live.operations)
        assertFalse(live.operations.contains("create_draft"))
        assertFalse(live.operations.contains("send_message"))
        assertEquals(ToolAvailability.PARTIAL, live.availability)
    }

    @Test
    fun missingProviderCannotLeavePlannerOperationsAvailable() {
        val live = ToolCapabilityCatalog.synchronizedWith(ConnectorRegistry())
        listOf("gmail", "github", "google-maps", "pescaia", "social-publishing").forEach { id ->
            val tool = live.single { it.id == id }
            assertTrue(tool.operations.isEmpty())
            assertEquals(ToolAvailability.NOT_IMPLEMENTED, tool.availability)
        }
    }

    @Test
    fun githubCatalogIsDerivedFromTheRegisteredProviderAndActionGate() {
        val operations = setOf(
            "list_repositories", "list_issues", "get_issue", "list_commits",
            "list_workflow_runs", "list_files", "get_file", "create_branch",
            "commit_changes", "create_pull_request", "delete_repository"
        )
        val github = provider(
            ConnectorId.GITHUB,
            operations,
            setOf(ConnectorCapability.SEARCH, ConnectorCapability.READ, ConnectorCapability.CREATE, ConnectorCapability.UPDATE)
        )
        val live = ToolCapabilityCatalog.synchronizedWith(ConnectorRegistry(listOf(github)))
            .single { it.id == "github" }

        assertEquals(operations - "delete_repository", live.operations)
        assertFalse(live.operations.contains("get_repository"))
        assertEquals(ToolAvailability.PARTIAL, live.availability)
    }

    @Test
    fun socialCatalogAggregatesOnlyRegisteredBrokerOperations() {
        val social = provider(
            ConnectorId.INSTAGRAM,
            setOf(
                "list_accounts", "create_publish_preview", "approve_publish",
                "publish", "get_publish_status", "disconnect_account", "delete_all"
            )
        )
        val live = ToolCapabilityCatalog.synchronizedWith(ConnectorRegistry(listOf(social)))
            .single { it.id == "social-publishing" }

        assertEquals(
            setOf("list_accounts", "create_publish_preview", "approve_publish", "publish", "get_publish_status", "disconnect_account"),
            live.operations
        )
        assertFalse(live.operations.contains("delete_all"))
        assertEquals(ToolAvailability.PARTIAL, live.availability)
    }

    @Test
    fun browserLimitationsAreExplicit() {
        val browser = ToolCapabilityCatalog.find("browser")!!
        assertEquals(ToolAvailability.PARTIAL, browser.availability)
        assertTrue(browser.limitation.contains("PDF"))
    }

    @Test
    fun calendarSeparatesPlannerReadFromReviewedUiHandoff() {
        val calendar = ToolCapabilityCatalog.find("calendar")!!
        assertEquals(ToolRisk.READ_ONLY, calendar.risk)
        assertEquals(setOf("read_events"), calendar.operations)
        assertTrue(calendar.limitation.contains("ACTION_INSERT"))
        assertFalse(calendar.operations.contains("create_event"))
    }

    @Test
    fun connectorProductCatalogCopiesExactProviderOperationManifest() {
        val provider = provider(
            ConnectorId.GITHUB,
            setOf("list_repositories"),
            setOf(ConnectorCapability.READ)
        )
        val synchronized = ConnectorCatalog.synchronizedWith(ConnectorRegistry(listOf(provider)))
        val github = synchronized.single { it.id == ConnectorId.GITHUB }

        assertEquals(setOf("list_repositories"), github.operations)
        assertTrue(github.isImplemented)
        assertFalse(github.capabilities.contains(ConnectorCapability.COMMENT))
    }

    @Test
    fun multimediaIsNotReportedOperationalWithoutAValidatedProvider() {
        val media = ToolCapabilityCatalog.find("media-generation")!!
        assertEquals(ToolAvailability.REQUIRES_CONFIGURATION, media.availability)
        assertTrue(media.limitation.contains("endpoint"))
    }

    @Test
    fun knowledgeLearningIsExplicitAndNotModelTraining() {
        val learning = ToolCapabilityCatalog.find("knowledge-learning")!!
        assertEquals(ToolAvailability.PARTIAL, learning.availability)
        assertTrue(learning.limitation.contains("No reentrena"))
    }

    @Test
    fun unavailableSandboxIsNeverPresentedAsOperational() {
        assertEquals(ToolAvailability.NOT_IMPLEMENTED, ToolCapabilityCatalog.find("code-sandbox")?.availability)
    }

    @Test
    fun nativeCalendarDescriptorDoesNotClaimDirectPlannerWrites() {
        val calendar = ConnectorCatalog.planned.single { it.id == ConnectorId.ANDROID_CALENDAR }
        assertTrue(calendar.capabilities.containsAll(setOf(ConnectorCapability.READ, ConnectorCapability.CREATE)))
        assertTrue(calendar.description.contains("preparar eventos"))
    }
}
