package com.orion.voicelab.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OrionSelfRepairManagerTest {

    @Test
    fun cacheCleanupIsOnlySuggestedBelowTheLowStorageThreshold() {
        assertTrue(OrionSelfRepairManager.shouldCleanCache(299L * 1024L * 1024L))
        assertFalse(OrionSelfRepairManager.shouldCleanCache(null))
        assertFalse(OrionSelfRepairManager.shouldCleanCache(300L * 1024L * 1024L))
        assertFalse(OrionSelfRepairManager.shouldCleanCache(2L * 1024L * 1024L * 1024L))
    }

    @Test
    fun repairRunnerRequiresValidatedInternet() {
        val context = RuntimeEnvironment.getApplication()
        assertFalse(OrionSelfRepairManager.hasValidatedInternet(context))
    }
}
