package com.orion.voicelab.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationBargeInPolicyTest {
    @Test
    fun onlyAllowsVoiceInterruptionWhileAssistantIsSpeaking() {
        assertTrue(ConversationState.SPEAKING.allowsVoiceBargeIn())
        assertFalse(ConversationState.PROCESSING.allowsVoiceBargeIn())
        assertFalse(ConversationState.LISTENING.allowsVoiceBargeIn())
        assertFalse(ConversationState.IDLE.allowsVoiceBargeIn())
        assertFalse(ConversationState.INTERRUPTED.allowsVoiceBargeIn())
        assertFalse(ConversationState.ERROR.allowsVoiceBargeIn())
    }
}
