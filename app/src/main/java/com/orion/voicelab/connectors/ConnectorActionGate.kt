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
        ConnectorId.PESCAIA to setOf("click", "fill", "select", "submit"),
        ConnectorId.INSTAGRAM to setOf("create_publish_preview", "approve_publish"),
        ConnectorId.TIKTOK to setOf("create_publish_preview", "approve_publish"),
        ConnectorId.YOUTUBE to setOf("create_publish_preview", "approve_publish"),
        ConnectorId.FACEBOOK to setOf("create_publish_preview", "approve_publish")
    )

    private val readOnlyOperationsByConnector = mapOf(
        ConnectorId.GMAIL to setOf("search_messages", "get_message", "read_latest_message"),
        ConnectorId.GITHUB to setOf(
            "list_repositories", "list_issues", "get_issue",
            "list_commits", "list_workflow_runs", "list_files", "get_file"
        ),
        ConnectorId.GOOGLE_MAPS to setOf("search_place", "navigate"),
        ConnectorId.PESCAIA to setOf("search_public", "inspect", "scroll"),
        ConnectorId.INSTAGRAM to setOf("list_accounts", "get_publish_status"),
        ConnectorId.TIKTOK to setOf("list_accounts", "get_publish_status"),
        ConnectorId.YOUTUBE to setOf("list_accounts", "get_publish_status"),
        ConnectorId.FACEBOOK to setOf("list_accounts", "get_publish_status"),
        ConnectorId.VERCEL to setOf("list_projects", "get_project_metadata", "list_deployments", "get_deployment_metadata")
    )

    fun evaluate(
        action: ConnectorAction,
        userRequestedExactAction: Boolean,
        connectorConnected: Boolean,
        vercelMutationPermit: VercelMutationPermit? = null,
        nowMs: Long = System.currentTimeMillis()
    ): ConnectorAuthorizationDecision {
        if (!connectorConnected) return ConnectorAuthorizationDecision.DENY
        if (action.connectorId == ConnectorId.VERCEL) {
            if (action.risk == ConnectorRisk.READ_ONLY) {
                if (!isReadOnlyOperation(ConnectorId.VERCEL, action.operation)) return ConnectorAuthorizationDecision.DENY
                return if (userRequestedExactAction) ConnectorAuthorizationDecision.ALLOW
                    else ConnectorAuthorizationDecision.REQUIRE_CONFIRMATION
            }
            return if (
                action.operation.trim().lowercase() in VercelChangeAuthorization.ALLOWED_MUTATIONS &&
                VercelChangeAuthorization.isValidPermit(vercelMutationPermit, action, nowMs)
            ) {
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
