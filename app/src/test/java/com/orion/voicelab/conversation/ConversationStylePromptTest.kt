package com.orion.voicelab.conversation

import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationStylePromptTest {
    @Test fun defaultPromptPrioritizesDirectContextualNaturalSpeech() {
        val prompt = ConversationSession.DEFAULT_SYSTEM_PROMPT
        assertTrue(prompt.contains("responde primero a lo que se pregunta"))
        assertTrue(prompt.contains("Usa el contexto de los turnos anteriores"))
        assertTrue(prompt.contains("no repitas información"))
        assertTrue(prompt.contains("pregunta solo una cosa breve"))
        assertTrue(prompt.contains("No inventes hechos"))
        assertTrue(prompt.contains("evita Markdown"))
    }
}
