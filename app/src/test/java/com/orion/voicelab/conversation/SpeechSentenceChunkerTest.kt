package com.orion.voicelab.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechSentenceChunkerTest {
    @Test fun keepsCommaClauseTogetherUntilSentenceBoundary() {
        val chunker = SpeechSentenceChunker()
        assertEquals(emptyList<String>(), chunker.appendToken("Hola, soy ORION y "))
        assertEquals(listOf("Hola, soy ORION y puedo ayudarte."), chunker.appendToken("puedo ayudarte."))
        assertNull(chunker.flush())
    }

    @Test fun flushesIncompleteLastSentenceAtEndOfGeneration() {
        val chunker = SpeechSentenceChunker()
        assertEquals(emptyList<String>(), chunker.appendToken("La respuesta es"))
        assertEquals("La respuesta es", chunker.flush())
    }

    @Test fun splitsVeryLongSentenceAtWordBoundary() {
        val chunker = SpeechSentenceChunker(maxClauseChars = 48)
        val output = chunker.appendToken("Esta respuesta tiene bastantes palabras y debe dividirse con cuidado ")
        assertEquals(1, output.size)
        assertTrue(output.first().length <= 48)
        assertTrue(chunker.flush()!!.isNotBlank())
    }
}
