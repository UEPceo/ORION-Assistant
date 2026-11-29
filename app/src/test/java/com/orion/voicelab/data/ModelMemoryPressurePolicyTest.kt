package com.orion.voicelab.data

import android.content.ComponentCallbacks2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelMemoryPressurePolicyTest {
    @Test
    fun uiHiddenReleasesIdleModelsToAvoidKeepingNativeModelsInBackground() {
        assertTrue(
            ModelMemoryPressurePolicy.shouldReleaseModels(
                trimLevel = ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
                availableRamMb = 2_000,
                lowMemory = false,
                callActive = false,
                inferenceActive = false,
                anyModelLoaded = true
            )
        )
    }

    @Test
    fun lowRamReleasesOnlyWhenIdle() {
        assertTrue(decide(availableRamMb = 650))
        assertFalse(decide(availableRamMb = 650, callActive = true))
        assertFalse(decide(availableRamMb = 650, inferenceActive = true))
    }

    @Test
    fun backgroundPressureReleasesLoadedIdleModels() {
        assertTrue(decide(trimLevel = ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
    }

    @Test
    fun runningCriticalPressureReleasesLoadedIdleModels() {
        assertTrue(decide(trimLevel = ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
    }

    @Test
    fun backgroundLevelFortyNeverReleasesModelsDuringCallOrInference() {
        assertFalse(decide(trimLevel = ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, callActive = true))
        assertFalse(decide(trimLevel = ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, inferenceActive = true))
    }

    @Test
    fun lowMemorySignalReleasesOnlyWhenIdle() {
        assertTrue(decide(lowMemory = true))
        assertFalse(decide(lowMemory = true, callActive = true))
        assertFalse(decide(lowMemory = true, inferenceActive = true))
    }

    @Test
    fun ramThresholdIsStrictlyBelowSevenHundredMegabytes() {
        // Isolate the RAM threshold from the default UI_HIDDEN trim signal,
        // which independently requires releasing idle native models.
        assertTrue(decide(trimLevel = 0, availableRamMb = 699))
        assertFalse(decide(trimLevel = 0, availableRamMb = 700))
    }

    @Test
    fun doesNotReleaseWhenNoModelsAreLoaded() {
        assertFalse(decide(anyModelLoaded = false))
    }

    private fun decide(
        trimLevel: Int = ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
        availableRamMb: Long = 2_000,
        lowMemory: Boolean = false,
        callActive: Boolean = false,
        inferenceActive: Boolean = false,
        anyModelLoaded: Boolean = true
    ) = ModelMemoryPressurePolicy.shouldReleaseModels(
        trimLevel, availableRamMb, lowMemory, callActive, inferenceActive, anyModelLoaded
    )
}
