package com.orion.voicelab.connectors

import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectorActionGateTest {
    @Test
    fun disconnectedProviderIsAlwaysDenied() {
        val action = ConnectorAction(
            connectorId = ConnectorId.GMAIL,
            operation = "search_messages",
            risk = ConnectorRisk.READ_ONLY
        )

        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(action, userRequestedExactAction = true, connectorConnected = false)
        )
    }

    @Test
    fun explicitReadRequestIsAllowedWhenConnected() {
        val action = ConnectorAction(
            connectorId = ConnectorId.GITHUB,
            operation = "list_repositories",
            risk = ConnectorRisk.READ_ONLY
        )

        assertEquals(
            ConnectorAuthorizationDecision.ALLOW,
            ConnectorActionGate.evaluate(action, userRequestedExactAction = true, connectorConnected = true)
        )
    }

    @Test
    fun unsolicitedReadRequiresConfirmation() {
        val action = ConnectorAction(
            connectorId = ConnectorId.GMAIL,
            operation = "search_messages",
            risk = ConnectorRisk.READ_ONLY
        )

        assertEquals(
            ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
            ConnectorActionGate.evaluate(action, userRequestedExactAction = false, connectorConnected = true)
        )
    }

    @Test
    fun implementedProviderOperationsRemainReadOnly() {
        listOf(
            ConnectorId.GITHUB to listOf("list_commits", "list_workflow_runs", "list_files", "get_file", "get_issue"),
            ConnectorId.GMAIL to listOf("get_message", "search_messages", "read_latest_message"),
            ConnectorId.GOOGLE_MAPS to listOf("search_place", "navigate"),
            ConnectorId.PESCAIA to listOf("search_public")
        ).forEach { (connector, operations) ->
            operations.forEach { operation ->
                assertEquals(
                    ConnectorAuthorizationDecision.ALLOW,
                    ConnectorActionGate.evaluate(
                        ConnectorAction(connector, operation),
                        userRequestedExactAction = true,
                        connectorConnected = true
                    )
                )
            }
        }
    }

    @Test
    fun sendCannotBeAllowedWhenIncorrectlyLabelledReadOnly() {
        val action = ConnectorAction(
            connectorId = ConnectorId.GMAIL,
            operation = "send_email",
            risk = ConnectorRisk.READ_ONLY
        )

        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(action, userRequestedExactAction = true, connectorConnected = true)
        )
    }

    @Test
    fun unknownListOrGetPrefixedOperationsCannotBypassReadOnlyGate() {
        listOf("list_and_delete", "get_then_delete", "search_and_send").forEach { operation ->
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.GITHUB, operation, risk = ConnectorRisk.READ_ONLY),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
        }
    }


    @Test
    fun unimplementedGithubOperationsAreNotWhitelisted() {
        listOf("get_repository", "list_pull_requests", "get_pull_request").forEach { operation ->
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.GITHUB, operation),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
        }
    }

    @Test
    fun githubCodeWritesRequireConfirmationAndCannotBeMislabelledReadOnly() {
        listOf("create_branch", "commit_changes", "create_pull_request").forEach { operation ->
            assertEquals(
                ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.GITHUB, operation, risk = ConnectorRisk.REVERSIBLE_WRITE),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.GITHUB, operation, risk = ConnectorRisk.READ_ONLY),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
        }
    }

    @Test
    fun unknownGithubWriteOperationIsDenied() {
        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(
                ConnectorAction(ConnectorId.GITHUB, "delete_repository", risk = ConnectorRisk.REVERSIBLE_WRITE),
                userRequestedExactAction = true,
                connectorConnected = true
            )
        )
    }

    @Test
    fun registeredSocialOperationsAreAllowlistedAndWritesRequireConfirmation() {
        listOf(ConnectorId.INSTAGRAM, ConnectorId.TIKTOK, ConnectorId.YOUTUBE, ConnectorId.FACEBOOK).forEach { id ->
            listOf("list_accounts", "get_publish_status").forEach { operation ->
                assertEquals(
                    ConnectorAuthorizationDecision.ALLOW,
                    ConnectorActionGate.evaluate(
                        ConnectorAction(id, operation, risk = ConnectorRisk.READ_ONLY),
                        userRequestedExactAction = true,
                        connectorConnected = true
                    )
                )
            }
            listOf("create_publish_preview", "approve_publish").forEach { operation ->
                assertEquals(
                    ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
                    ConnectorActionGate.evaluate(
                        ConnectorAction(id, operation, risk = ConnectorRisk.REVERSIBLE_WRITE),
                        userRequestedExactAction = true,
                        connectorConnected = true
                    )
                )
            }
            assertEquals(
                ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
                ConnectorActionGate.evaluate(
                    ConnectorAction(id, "publish", risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
            assertEquals(
                ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
                ConnectorActionGate.evaluate(
                    ConnectorAction(id, "disconnect_account", risk = ConnectorRisk.DESTRUCTIVE),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(id, "publish_post", risk = ConnectorRisk.READ_ONLY),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(id, "list_accounts", risk = ConnectorRisk.READ_ONLY),
                    userRequestedExactAction = true,
                    connectorConnected = false
                )
            )
        }
    }

    @Test
    fun externalSideEffectsAlwaysRequireConfirmation() {
        val action = ConnectorAction(
            connectorId = ConnectorId.GMAIL,
            operation = "send_message",
            risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT
        )

        assertEquals(
            ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
            ConnectorActionGate.evaluate(action, userRequestedExactAction = true, connectorConnected = true)
        )
    }

    @Test
    fun genericPlaceholderOperationsAreNotWhitelisted() {
        listOf("search", "read", "list", "get", "fetch", "inspect", "profile", "status").forEach { operation ->
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.GITHUB, operation),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
        }
    }

}
