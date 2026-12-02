package com.orion.voicelab.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelReleaseSafetyPolicyTest {
    @Test
    fun idleEngineAndIdleInferenceAllowRelease() {
        assertTrue(ModelReleaseSafetyPolicy.canReleaseModels(
            engineBusy = false,
            inferenceActive = false
        ))
    }

    @Test
    fun activeVoiceTurnOrPlaybackPreventsRelease() {
        assertFalse(ModelReleaseSafetyPolicy.canReleaseModels(
            engineBusy = true,
            inferenceActive = false
        ))
    }

    @Test
    fun standaloneInferencePreventsReleaseWhenConversationEngineIsIdle() {
        assertFalse(ModelReleaseSafetyPolicy.canReleaseModels(
            engineBusy = false,
            inferenceActive = true
        ))
    }

    @Test
    fun releaseIsAllowedAfterInferenceAndPlaybackFinish() {
        assertTrue(ModelReleaseSafetyPolicy.canReleaseModels(
            engineBusy = false,
            inferenceActive = false
        ))
    }
}
