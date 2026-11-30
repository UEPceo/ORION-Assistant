package com.orion.voicelab.connectors

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectorCatalogSyncTest {
    @Test
    fun registeredProviderDescriptorsOverrideCatalogCapabilitiesAndNames() = runBlocking {
        val provider = object : OrionConnector {
            override val descriptor = ConnectorDescriptor(
                id = ConnectorId.GITHUB,
                displayName = "GitHub API",
                description = "Read-only adapter in this test",
                capabilities = setOf(ConnectorCapability.READ),
                isImplemented = true,
                operations = setOf("list_repositories")
            )
            override suspend fun connectionState() = ConnectorConnectionState.CONNECTED
            override suspend fun execute(action: ConnectorAction) = ConnectorResult.Success("ok")
        }
        val synchronized = ConnectorCatalog.synchronizedWith(ConnectorRegistry(listOf(provider)))
        val github = synchronized.single { it.id == ConnectorId.GITHUB }
        assertEquals("GitHub API", github.displayName)
        assertEquals(setOf(ConnectorCapability.READ), github.capabilities)
        assertTrue(github.isImplemented)
        assertEquals(setOf("list_repositories"), github.operations)
    }

    @Test
    fun unregisteredExternalProviderCannotRemainMarkedAsImplemented() {
        val synchronized = ConnectorCatalog.synchronizedWith(ConnectorRegistry())
        assertFalse(synchronized.single { it.id == ConnectorId.GMAIL }.isImplemented)
        assertFalse(synchronized.single { it.id == ConnectorId.GITHUB }.isImplemented)
        assertTrue(synchronized.single { it.id == ConnectorId.GMAIL }.operations.isEmpty())
        assertTrue(synchronized.single { it.id == ConnectorId.GITHUB }.operations.isEmpty())
    }

    @Test
    fun socialPlatformsAreExplicitlyPlannedAndNeverReportedAsOperational() {
        val synchronized = ConnectorCatalog.synchronizedWith(ConnectorRegistry())
        listOf(ConnectorId.INSTAGRAM, ConnectorId.TIKTOK, ConnectorId.YOUTUBE, ConnectorId.FACEBOOK).forEach { id ->
            val descriptor = synchronized.single { it.id == id }
            assertFalse(descriptor.isImplemented)
            assertTrue(descriptor.capabilities.isEmpty())
        }
    }


    @Test
    fun registeredButUnimplementedProviderCannotBePromotedByCatalogSync() {
        val provider = object : OrionConnector {
            override val descriptor = ConnectorDescriptor(
                id = ConnectorId.GMAIL,
                displayName = "Gmail stub",
                description = "Not implemented",
                capabilities = setOf(ConnectorCapability.SEARCH),
                isImplemented = false,
                operations = setOf("search_messages")
            )
            override suspend fun connectionState() = ConnectorConnectionState.DISABLED
            override suspend fun execute(action: ConnectorAction) =
                ConnectorResult.Failure("not implemented", false)
        }
        val gmail = ConnectorCatalog.synchronizedWith(ConnectorRegistry(listOf(provider)))
            .single { it.id == ConnectorId.GMAIL }

        assertFalse(gmail.isImplemented)
        assertTrue(gmail.capabilities.isEmpty())
        assertTrue(gmail.operations.isEmpty())
    }

    @Test
    fun nativeAndroidFlowsRemainImplementedWithoutExternalRegistryAdapters() {
        val synchronized = ConnectorCatalog.synchronizedWith(ConnectorRegistry())
        assertTrue(synchronized.single { it.id == ConnectorId.ANDROID_NOTES }.isImplemented)
        assertTrue(synchronized.single { it.id == ConnectorId.ANDROID_CALENDAR }.isImplemented)
    }
}
