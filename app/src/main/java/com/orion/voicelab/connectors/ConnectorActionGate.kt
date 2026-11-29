package com.orion.voicelab.connectors

enum class ConnectorAuthorizationDecision {
    ALLOW,
    REQUIRE_CONFIRMATION,
    DENY
}

/**
 * Central safety gate. Provider adapters must not bypass this policy.
 * Operation names are checked as a second line of defense: a caller cannot make a
 * write operation safe merely by labelling its risk READ_ONLY.
 */
object ConnectorActionGate {
    private val writeOperationsByConnector = mapOf(
        ConnectorId.GITHUB to setOf("create_branch", "commit_changes", "create_pull_request"),
        ConnectorId.PESCAIA to setOf("click", "fill", "select", "submit")
    )

    private val vercelMutationOperations = setOf(
        "create_project", "update_project", "delete_project",
        "create_deployment", "deploy", "promote_deployment", "rollback_deployment",
        "cancel_deployment", "trigger_build", "trigger_deployment",
        "create_environment_variable", "update_environment_variable", "delete_environment_variable",
        "create_domain", "update_domain", "delete_domain",
        "create_database", "create_storage", "create_integration",
        "run_function", "execute_function"
    )

    private val readOnlyOperationsByConnector = mapOf(
        ConnectorId.GMAIL to setOf("search_messages", "get_message", "read_latest_message"),
        ConnectorId.GITHUB to setOf(
            "list_repositories", "list_issues", "get_issue",
            "list_commits", "list_workflow_runs", "list_files", "get_file"
        ),
        ConnectorId.GOOGLE_MAPS to setOf("search_place", "navigate"),
        ConnectorId.PESCAIA to setOf("search_public", "inspect", "scroll"),
        ConnectorId.VERCEL to setOf("list_projects", "get_project_metadata", "list_deployments", "get_deployment_metadata")
    )

    fun evaluate(
        action: ConnectorAction,
        userRequestedExactAction: Boolean,
        connectorConnected: Boolean,
        vercelMutationAuthorized: Boolean = false
    ): ConnectorAuthorizationDecision {
        if (!connectorConnected) return ConnectorAuthorizationDecision.DENY
        if (action.connectorId == ConnectorId.VERCEL) {
            if (action.risk == ConnectorRisk.READ_ONLY) {
                if (!isReadOnlyOperation(ConnectorId.VERCEL, action.operation)) return ConnectorAuthorizationDecision.DENY
                return if (userRequestedExactAction) ConnectorAuthorizationDecision.ALLOW
                    else ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION
            }
            val operation = action.operation.trim().lowercase()
            return if (vercelMutationAuthorized && operation in vercelMutationOperations) {
                ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION
            } else {
                ConnectorAuthorizationDecision.DENY
            }
        }

        return when (action.risk) {
            ConnectorRisk.READ_ONLY -> {
                if (!isReadOnlyOperation(action.connectorId, action.operation)) {
                    ConnectorAuthorizationDecision.DENY
                } else if (userRequestedExactAction) {
                    ConnectorAuthorizationDecision.ALLOW
                } else {
                    ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION
                }
            }

            ConnectorRisk.REVERSIBLE_WRITE -> {
                if (action.operation.trim().lowercase() in writeOperationsByConnector[action.connectorId].orEmpty()) {
                    ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION
                } else ConnectorAuthorizationDecision.DENY
            }
            ConnectorRisk.EXTERNAL_SIDE_EFFECT,
            ConnectorRisk.DESTRUCTIVE -> {
                if (action.connectorId == ConnectorId.PESCAIA &&
                    action.operation.trim().lowercase() !in writeOperationsByConnector[ConnectorId.PESCAIA].orEmpty()
                ) ConnectorAuthorizationDecision.DENY
                else ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION
            }
        }
    }

    private fun isReadOnlyOperation(connectorId: ConnectorId, operation: String): Boolean {
        val normalized = operation.trim().lowercase()
        return normalized in readOnlyOperationsByConnector[connectorId].orEmpty()
    }
}
