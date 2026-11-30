package com.orion.voicelab.connectors

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VercelChangeAuthorizationTest {
    @Test
    fun exactPhraseIsValidOnlyForTheNextTwoMinuteAuthorizationWindow() {
        val phrase = VercelChangeAuthorization.REQUIRED_PHRASE
        assertTrue(VercelChangeAuthorization.isRecentAuthorizationMessage(phrase, 1_000L, 1_001L))
        assertTrue(VercelChangeAuthorization.isRecentAuthorizationMessage(
            phrase, 1_000L, 1_000L + VercelChangeAuthorization.PERMIT_TTL_MS
        ))
        assertTrue(!VercelChangeAuthorization.isRecentAuthorizationMessage(
            phrase, 1_000L, 1_001L + VercelChangeAuthorization.PERMIT_TTL_MS
        ))
        assertTrue(!VercelChangeAuthorization.isRecentAuthorizationMessage(
            "Autorizo Vercel", 1_000L, 1_001L
        ))
    }

    @Test
    fun permitIsConsumedOnlyAfterConfirmationAndCannotBeReused() = runBlocking {
        val connector = FakeVercelConnector()
        val dispatcher = ConnectorDispatcher(ConnectorRegistry(listOf(connector)))
        val action = ConnectorAction(
            connectorId = ConnectorId.VERCEL,
            operation = "deploy",
            arguments = mapOf("project_id" to "prj_123", "target" to "production"),
            risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT
        )
        val permit = VercelChangeAuthorization.issuePermit(
            VercelChangeAuthorization.REQUIRED_PHRASE,
            action
        ) ?: error("Expected a scoped permit")

        val pending = dispatcher.dispatch(
            action = action,
            userRequestedExactAction = true,
            userConfirmed = false,
            vercelMutationPermit = permit
        )
        assertTrue(pending is ConnectorResult.ConfirmationRequired)
        assertEquals(0, connector.executions)

        val confirmed = dispatcher.dispatch(
            action = action,
            userRequestedExactAction = true,
            userConfirmed = true,
            vercelMutationPermit = permit
        )
        assertTrue(confirmed is ConnectorResult.Success)
        assertEquals(1, connector.executions)

        val replay = dispatcher.dispatch(
            action = action,
            userRequestedExactAction = true,
            userConfirmed = true,
            vercelMutationPermit = permit
        )
        assertTrue(replay is ConnectorResult.Failure)
        assertEquals(1, connector.executions)
    }

    @Test
    fun permitExpiresAndCannotBeReplayedAgainstChangedArguments() {
        val action = ConnectorAction(
            connectorId = ConnectorId.VERCEL,
            operation = "deploy",
            arguments = mapOf("project_id" to "prj_123"),
            risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT
        )
        val permit = VercelChangeAuthorization.issuePermit(
            VercelChangeAuthorization.REQUIRED_PHRASE,
            action,
            nowMs = 1_000L
        ) ?: error("Expected a scoped permit")
        assertTrue(VercelChangeAuthorization.isValidPermit(permit, action, nowMs = 1_001L))
        assertTrue(!VercelChangeAuthorization.isValidPermit(
            permit, action, nowMs = 1_000L + VercelChangeAuthorization.PERMIT_TTL_MS + 1
        ))
        assertTrue(!VercelChangeAuthorization.isValidPermit(
            permit,
            action.copy(arguments = mapOf("project_id" to "prj_other")),
            nowMs = 1_001L
        ))
    }

    @Test
    fun confirmationPromptNeverLeaksEnvironmentVariableValues() = runBlocking {
        val dispatcher = ConnectorDispatcher(ConnectorRegistry(listOf(FakeVercelConnector())))
        val action = ConnectorAction(
            connectorId = ConnectorId.VERCEL,
            operation = "create_environment_variable",
            arguments = mapOf(
                "project_id" to "prj_123",
                "key" to "PROVIDER_SECRET",
                "environment" to "production",
                "value" to "DO_NOT_DISPLAY_THIS_SECRET"
            ),
            risk = ConnectorRisk.REVERSIBLE_WRITE
        )
        val permit = VercelChangeAuthorization.issuePermit(
            VercelChangeAuthorization.REQUIRED_PHRASE,
            action
        ) ?: error("Expected a scoped permit")
        val result = dispatcher.dispatch(
            action = action,
            userRequestedExactAction = true,
            vercelMutationPermit = permit
        )
        assertTrue(result is ConnectorResult.ConfirmationRequired)
        val prompt = (result as ConnectorResult.ConfirmationRequired).prompt
        assertTrue(prompt.contains("project_id=prj_123"))
        assertTrue(!prompt.contains("DO_NOT_DISPLAY_THIS_SECRET"))
    }

    private class FakeVercelConnector : OrionConnector {
        var executions = 0
        override val descriptor = ConnectorDescriptor(
            id = ConnectorId.VERCEL,
            displayName = "Vercel",
            description = "Test adapter",
            capabilities = setOf(ConnectorCapability.UPDATE),
            isImplemented = true,
            operations = setOf("deploy", "create_environment_variable", "list_projects", "get_project_metadata", "list_deployments", "get_deployment_metadata")
        )
        override suspend fun connectionState() = ConnectorConnectionState.CONNECTED
        override suspend fun execute(action: ConnectorAction): ConnectorResult {
            executions++
            return ConnectorResult.Success("Executed")
        }
    }
}
