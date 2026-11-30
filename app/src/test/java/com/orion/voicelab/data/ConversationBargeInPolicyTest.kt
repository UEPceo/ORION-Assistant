package com.orion.voicelab.data

import com.orion.voicelab.data.VoiceBargeInGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationBargeInPolicyTest {
    @Test
    fun onlyAllowsVoiceInterruptionWhileAssistantIsSpeaking() {
        assertTrue(ConversationState.SPEAKING.allowsVoiceBargeIn(playbackActive = true))
        assertFalse(ConversationState.SPEAKING.allowsVoiceBargeIn(playbackActive = false))
        assertFalse(ConversationState.PROCESSING.allowsVoiceBargeIn(playbackActive = true))
        assertFalse(ConversationState.LISTENING.allowsVoiceBargeIn(playbackActive = true))
        assertFalse(ConversationState.IDLE.allowsVoiceBargeIn(playbackActive = true))
        assertFalse(ConversationState.INTERRUPTED.allowsVoiceBargeIn(playbackActive = true))
        assertFalse(ConversationState.ERROR.allowsVoiceBargeIn(playbackActive = true))
    }
    @Test
    fun bargeInUsesShortSustainedEnergyWithoutWaitingForVadEndpoint() {
        val gate = VoiceBargeInGate(minimumRms = 0.025f, requiredFrames = 6)
        repeat(5) {
            assertFalse(gate.observe(0.06f, eligible = true, muted = false))
        }
        assertTrue(gate.observe(0.06f, eligible = true, muted = false))
    }

    @Test
    fun bargeInGateRejectsNoiseResetsAndHonorsMuteAndPlaybackState() {
        val gate = VoiceBargeInGate(minimumRms = 0.025f, requiredFrames = 3)
        assertFalse(gate.observe(0.08f, eligible = true, muted = false))
        assertFalse(gate.observe(0.01f, eligible = true, muted = false))
        repeat(2) {
            assertFalse(gate.observe(0.08f, eligible = true, muted = false))
        }
        assertFalse(gate.observe(0.08f, eligible = false, muted = false))
        assertFalse(gate.observe(0.08f, eligible = true, muted = true))
        repeat(2) {
            assertFalse(gate.observe(0.08f, eligible = true, muted = false))
        }
        assertTrue(gate.observe(0.08f, eligible = true, muted = false))
    }

}
