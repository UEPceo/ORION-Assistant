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
            ConnectorId.GOOGLE_MAPS to listOf("search_place"),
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
    fun mapsNavigationRequiresConfirmationAsAnExternalIntent() {
        assertEquals(
            ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
            ConnectorActionGate.evaluate(
                ConnectorAction(ConnectorId.GOOGLE_MAPS, "navigate", risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT),
                userRequestedExactAction = true,
                connectorConnected = true
            )
        )
        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(
                ConnectorAction(ConnectorId.GOOGLE_MAPS, "navigate", risk = ConnectorRisk.READ_ONLY),
                userRequestedExactAction = true,
                connectorConnected = true
            )
        )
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
                assertEquals(ConnectorAuthorizationDecision.ALLOW, ConnectorActionGate.evaluate(
                    ConnectorAction(id, operation, risk = ConnectorRisk.READ_ONLY),
                    userRequestedExactAction = true, connectorConnected = true
                ))
            }
            listOf("create_publish_preview", "approve_publish").forEach { operation ->
                assertEquals(ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION, ConnectorActionGate.evaluate(
                    ConnectorAction(id, operation, risk = ConnectorRisk.REVERSIBLE_WRITE),
                    userRequestedExactAction = true, connectorConnected = true
                ))
            }
            assertEquals(ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION, ConnectorActionGate.evaluate(
                ConnectorAction(id, "publish", risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT),
                userRequestedExactAction = true, connectorConnected = true
            ))
            assertEquals(ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION, ConnectorActionGate.evaluate(
                ConnectorAction(id, "disconnect_account", risk = ConnectorRisk.DESTRUCTIVE),
                userRequestedExactAction = true, connectorConnected = true
            ))
            assertEquals(ConnectorAuthorizationDecision.DENY, ConnectorActionGate.evaluate(
                ConnectorAction(id, "publish_post", risk = ConnectorRisk.READ_ONLY),
                userRequestedExactAction = true, connectorConnected = true
            ))
            assertEquals(ConnectorAuthorizationDecision.DENY, ConnectorActionGate.evaluate(
                ConnectorAction(id, "list_accounts", risk = ConnectorRisk.READ_ONLY),
                userRequestedExactAction = true, connectorConnected = false
            ))
        }
    }

    @Test
    fun unimplementedGmailSendIsDeniedRatherThanAdvertisedAsConfirmable() {
        val action = ConnectorAction(
            connectorId = ConnectorId.GMAIL,
            operation = "send_message",
            risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT
        )

        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(action, userRequestedExactAction = true, connectorConnected = true)
        )
    }


    @Test
    fun providerOperationManifestsMustBeCoveredByTheCentralAuthorizationAllowlist() {
        val manifests = mapOf(
            ConnectorId.GMAIL to setOf("search_messages", "get_message", "read_latest_message"),
            ConnectorId.GITHUB to setOf(
                "get_file", "create_branch", "commit_changes", "create_pull_request",
                "list_repositories", "get_issue", "list_commits", "list_workflow_runs",
                "list_files", "list_issues"
            ),
            ConnectorId.GOOGLE_MAPS to setOf("search_place", "navigate"),
            ConnectorId.PESCAIA to setOf("search_public", "inspect", "click", "fill", "select", "submit", "scroll"),
            ConnectorId.INSTAGRAM to setOf(
                "list_accounts", "create_publish_preview", "approve_publish", "publish",
                "get_publish_status", "disconnect_account"
            )
        )
        manifests.forEach { (connector, operations) ->
            assertEquals(emptySet<String>(), operations - ConnectorActionGate.knownOperations(connector))
        }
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
 
    @Test
    fun pescaiaInspectionAndScrollAreExplicitReadOnlyOperations() {
        listOf("inspect", "scroll").forEach { operation ->
            assertEquals(
                ConnectorAuthorizationDecision.ALLOW,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.PESCAIA, operation, risk = ConnectorRisk.READ_ONLY),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
        }
    }

    @Test
    fun unknownPescaiaExternalOperationsAreDeniedEvenWithHighRiskLabel() {
        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(
                ConnectorAction(ConnectorId.PESCAIA, "delete_account", risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT),
                userRequestedExactAction = true,
                connectorConnected = true
            )
        )
    }

    @Test
    fun pescaiaDomMutationsAlwaysRequireApprovalAndCannotBeMislabelledReadOnly() {
        listOf("click", "fill", "select", "submit").forEach { operation ->
            assertEquals(
                ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.PESCAIA, operation, risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.PESCAIA, operation, risk = ConnectorRisk.READ_ONLY),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
        }
    }


    @Test
    fun vercelMutationsAreDeniedWithoutExactOwnerAuthorization() {
        listOf(ConnectorRisk.REVERSIBLE_WRITE, ConnectorRisk.EXTERNAL_SIDE_EFFECT, ConnectorRisk.DESTRUCTIVE).forEach { risk ->
            assertEquals(
                ConnectorAuthorizationDecision.DENY,
                ConnectorActionGate.evaluate(
                    ConnectorAction(ConnectorId.VERCEL, "deploy", risk = risk),
                    userRequestedExactAction = true,
                    connectorConnected = true
                )
            )
        }
    }

    @Test
    fun exactVercelAuthorizationCreatesPermitBoundToOneOperationAndArgumentSet() {
        val action = ConnectorAction(
            ConnectorId.VERCEL,
            "deploy",
            arguments = mapOf("project_id" to "prj_123", "target" to "production"),
            risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT
        )
        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(action, true, true)
        )
        val permit = VercelChangeAuthorization.issuePermit(
            VercelChangeAuthorization.REQUIRED_PHRASE,
            action
        )
        org.junit.Assert.assertNotNull(permit)
        assertEquals(
            ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION,
            ConnectorActionGate.evaluate(
                action,
                userRequestedExactAction = true,
                connectorConnected = true,
                vercelMutationPermit = permit
            )
        )
        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(
                action.copy(arguments = action.arguments + ("project_id" to "prj_other")),
                userRequestedExactAction = true,
                connectorConnected = true,
                vercelMutationPermit = permit
            )
        )
    }

    @Test
    fun vercelReadOnlyMetadataIsAllowlistedAndUnknownOperationsAreDenied() {
        assertEquals(
            ConnectorAuthorizationDecision.ALLOW,
            ConnectorActionGate.evaluate(
                ConnectorAction(ConnectorId.VERCEL, "list_projects", risk = ConnectorRisk.READ_ONLY),
                userRequestedExactAction = true,
                connectorConnected = true
            )
        )
        assertEquals(
            ConnectorAuthorizationDecision.DENY,
            ConnectorActionGate.evaluate(
                ConnectorAction(ConnectorId.VERCEL, "get_environment_secret_values", risk = ConnectorRisk.READ_ONLY),
                userRequestedExactAction = true,
                connectorConnected = true
            )
        )
    }

    @Test
    fun vercelAuthorizationPhraseMustBeTheEntireUnmodifiedUserMessage() {
        assertEquals(
            true,
            VercelChangeAuthorization.isExplicitlyAuthorized("Cambio autorizado por Eduardo alamo García")
        )
        assertEquals(
            false,
            VercelChangeAuthorization.isExplicitlyAuthorized("Por favor: Cambio autorizado por Eduardo alamo García")
        )
        assertEquals(
            false,
            VercelChangeAuthorization.isExplicitlyAuthorized("Cambio autorizado por Eduardo Álamo García")
        )
        assertEquals(
            false,
            VercelChangeAuthorization.isExplicitlyAuthorized("Cambio autorizado por Eduardo alamo García ")
        )
    }


    @Test
    fun exactPhraseCannotCreatePermitForUnknownVercelOperation() {
        val action = ConnectorAction(
            ConnectorId.VERCEL,
            "delete_all_resources",
            arguments = mapOf("resource" to "everything"),
            risk = ConnectorRisk.DESTRUCTIVE
        )
        assertEquals(
            null,
            VercelChangeAuthorization.issuePermit(VercelChangeAuthorization.REQUIRED_PHRASE, action)
        )
    }

}
