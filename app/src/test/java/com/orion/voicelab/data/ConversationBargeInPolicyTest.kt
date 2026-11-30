package com.orion.voicelab.data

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
}
