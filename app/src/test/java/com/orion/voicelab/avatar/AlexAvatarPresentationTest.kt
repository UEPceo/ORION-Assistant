package com.orion.voicelab.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlexAvatarPresentationTest {
    @Test fun avatarMouthEnvelopeIsDrivenByPlaybackAndClamped() {
        assertEquals(0f, AlexLipSyncEnvelope.mouthOpen(0.7f, false), 0.001f)
        assertEquals(0f, AlexLipSyncEnvelope.mouthOpen(-1f, true), 0.001f)
        assertEquals(0.45f, AlexLipSyncEnvelope.mouthOpen(0.45f, true), 0.001f)
        assertEquals(1f, AlexLipSyncEnvelope.mouthOpen(2f, true), 0.001f)
    }

    @Test fun threeDimensionalActivationUsesConservativeRamGate() {
        assertFalse(AlexAvatarAssets.canActivate3d(700, 16L * 1024L * 1024L))
        assertTrue(AlexAvatarAssets.canActivate3d(1200, 16L * 1024L * 1024L))
        assertFalse(AlexAvatarAssets.canActivate3d(1200, 80L * 1024L * 1024L))
    }

    @Test fun renderProfilesTradeDetailForPerformance() {
        val performance = AlexVisualSettings.renderProfile(AlexVisualPreference.PERFORMANCE)
        val balanced = AlexVisualSettings.renderProfile(AlexVisualPreference.BALANCED)
        val quality = AlexVisualSettings.renderProfile(AlexVisualPreference.QUALITY)
        assertTrue(performance.targetFps < balanced.targetFps)
        assertTrue(balanced.targetFps < quality.targetFps)
        assertTrue(performance.renderScale < balanced.renderScale)
        assertTrue(balanced.renderScale < quality.renderScale)
        assertFalse(performance.shadowsEnabled)
        assertTrue(quality.shadowsEnabled)
        assertFalse(performance.antiAliasing)
        assertTrue(quality.antiAliasing)
    }

    @Test fun runtimeMemoryEstimateHasMinimumReserve() {
        assertEquals(96L, AlexAvatarAssets.estimatedRuntimeMb(1L * 1024L * 1024L))
        assertEquals(192L, AlexAvatarAssets.estimatedRuntimeMb(64L * 1024L * 1024L))
    }
}
