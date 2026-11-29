package com.orion.voicelab.connectors

import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialOrionConnectorTest {
    @Test
    fun connectedSocialAdapterIsRegisteredAndListsOnlySafeAccountMetadata() = runBlocking {
        val api = FakeSocialBroker()
        val connector = SocialOrionConnector(SocialBrokerProvider.INSTAGRAM, api)
        assertEquals(ConnectorConnectionState.CONNECTED, connector.connectionState())
        val dispatcher = ConnectorDispatcher(ConnectorRegistry(listOf(connector)))
        val result = dispatcher.dispatch(
            ConnectorAction(
                connectorId = ConnectorId.INSTAGRAM,
                operation = "list_accounts",
                risk = ConnectorRisk.READ_ONLY
            ),
            userRequestedExactAction = true
        )
        assertTrue(result is ConnectorResult.Success)
        val success = result as ConnectorResult.Success
        assertTrue(success.summary.contains("PescaIA"))
        val metadata = org.json.JSONArray(success.externalId!!)
        assertEquals("account-12345678", metadata.getJSONObject(0).getString("id"))
        assertEquals("PescaIA", metadata.getJSONObject(0).getString("displayName"))
    }

    @Test
    fun connectionStatePropagatesCoroutineCancellation() = runBlocking {
        val api = FakeSocialBroker().apply { cancelOnConfigured = true }
        val connector = SocialOrionConnector(SocialBrokerProvider.INSTAGRAM, api)
        var cancelled = false
        try {
            connector.connectionState()
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun accountMetadataHandoffIsBoundedAndStripsControlCharacters() = runBlocking {
        val api = FakeSocialBroker()
        api.accounts = (1..30).map { index ->
            SocialBrokerAccount(
                id = "account-${index.toString().padStart(8, '0')}",
                provider = SocialBrokerProvider.INSTAGRAM,
                providerAccountId = "provider-$index-" + "x".repeat(300),
                displayName = "PescaIA\n" + "N".repeat(300),
                scopes = (1..30).map { "scope-$it-" + "s".repeat(100) }
            )
        }
        val connector = SocialOrionConnector(SocialBrokerProvider.INSTAGRAM, api)
        val result = connector.execute(
            ConnectorAction(
                connectorId = ConnectorId.INSTAGRAM,
                operation = "list_accounts",
                risk = ConnectorRisk.READ_ONLY
            )
        ) as ConnectorResult.Success
        val metadata = org.json.JSONArray(result.externalId!!)
        assertEquals(10, metadata.length())
        assertTrue(result.externalId.length <= 16_384)
        assertTrue(result.summary.length <= 2_000)
        val first = metadata.getJSONObject(0)
        assertEquals(128, first.getString("providerAccountId").length)
        assertEquals(128, first.getString("displayName").length)
        assertEquals(12, first.getJSONArray("scopes").length())
        assertTrue(!first.getString("displayName").contains("\n"))
    }

    @Test
    fun previewHandoffContainsTheExactDraftAndContentHash() = runBlocking {
        val connector = SocialOrionConnector(SocialBrokerProvider.INSTAGRAM, FakeSocialBroker())
        val result = connector.execute(
            ConnectorAction(
                connectorId = ConnectorId.INSTAGRAM,
                operation = "create_publish_preview",
                arguments = mapOf(
                    "account_id" to "account-12345678",
                    "content_json" to """{"type":"IMAGE","mediaUrl":"https://media.example.com/image.jpg","caption":"Test"}"""
                ),
                risk = ConnectorRisk.REVERSIBLE_WRITE
            )
        )
        assertTrue(result is ConnectorResult.Success)
        val handoff = JSONObject((result as ConnectorResult.Success).externalId!!)
        assertEquals("draft-12345678", handoff.getString("draftId"))
        assertEquals("hash-123456", handoff.getString("contentHash"))
    }

    @Test
    fun socialPublicationRequiresDispatcherConfirmationAndUsesSingleApproval() = runBlocking {
        val api = FakeSocialBroker()
        val connector = SocialOrionConnector(SocialBrokerProvider.TIKTOK, api)
        val dispatcher = ConnectorDispatcher(ConnectorRegistry(listOf(connector)))
        val action = ConnectorAction(
            connectorId = ConnectorId.TIKTOK,
            operation = "publish",
            arguments = mapOf("approval_id" to "approval-12345678"),
            risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT
        )

        val pending = dispatcher.dispatch(action, userRequestedExactAction = true)
        assertTrue(pending is ConnectorResult.ConfirmationRequired)
        assertEquals(0, api.publishCalls)

        val confirmed = dispatcher.dispatch(
            action,
            userRequestedExactAction = true,
            userConfirmed = true
        )
        assertTrue(confirmed is ConnectorResult.Success)
        val receipt = JSONObject((confirmed as ConnectorResult.Success).externalId!!)
        assertEquals("PUBLISHED", receipt.getString("status"))
        assertEquals(1, api.publishCalls)
    }

    @Test
    fun socialAdapterRejectsWrongRiskAndUnknownOperations() = runBlocking {
        val api = FakeSocialBroker()
        val connector = SocialOrionConnector(SocialBrokerProvider.YOUTUBE, api)
        val wrongRisk = connector.execute(
            ConnectorAction(
                connectorId = ConnectorId.YOUTUBE,
                operation = "publish",
                arguments = mapOf("approval_id" to "approval-12345678"),
                risk = ConnectorRisk.READ_ONLY
            )
        )
        val unknown = connector.execute(
            ConnectorAction(
                connectorId = ConnectorId.YOUTUBE,
                operation = "delete_everything",
                risk = ConnectorRisk.DESTRUCTIVE
            )
        )
        assertTrue(wrongRisk is ConnectorResult.Failure)
        assertTrue(unknown is ConnectorResult.Failure)
        assertEquals(0, api.publishCalls)
    }

    private class FakeSocialBroker : SocialBrokerOperations {
        var publishCalls = 0
        var cancelOnConfigured = false
        var accounts = listOf(
            SocialBrokerAccount("account-12345678", SocialBrokerProvider.INSTAGRAM, "provider-id", "PescaIA", emptyList())
        )
        override suspend fun isConfigured(): Boolean {
            if (cancelOnConfigured) throw CancellationException("test cancellation")
            return true
        }
        override suspend fun hasSession(provider: SocialBrokerProvider) = true
        override suspend fun listAccounts(provider: SocialBrokerProvider) = accounts
        override suspend fun createPublishPreview(
            provider: SocialBrokerProvider,
            accountId: String,
            content: JSONObject
        ) = JSONObject().put("draftId", "draft-12345678").put("contentHash", "hash-123456").put("destination", "PescaIA")
        override suspend fun approvePublish(
            provider: SocialBrokerProvider,
            draftId: String,
            contentHash: String,
            userConfirmed: Boolean
        ) = JSONObject().put("approvalId", "approval-12345678")
        override suspend fun publish(provider: SocialBrokerProvider, approvalId: String): JSONObject {
            publishCalls++
            return JSONObject().put("status", "PUBLISHED").put("idempotencyKey", "receipt-12345678")
        }
        override suspend fun getPublishStatus(provider: SocialBrokerProvider, idempotencyKey: String) =
            JSONObject().put("status", "PUBLISHED")
        override suspend fun disconnect(provider: SocialBrokerProvider, accountId: String) = Unit
    }
}
