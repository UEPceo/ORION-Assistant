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

    @Test fun splitsVeryLongSentenceAtWordBoundaryWithoutLosingText() {
        val chunker = SpeechSentenceChunker(maxClauseChars = 48)
        val source = "Esta respuesta tiene bastantes palabras y debe dividirse con cuidado "
        val output = chunker.appendToken(source)
        val tail = chunker.flush()

        assertTrue("Expected at least one bounded chunk", output.isNotEmpty())
        assertTrue("Every emitted chunk must respect the configured maximum: $output",
            output.all { it.length <= 48 })
        assertTrue("Expected the remaining words to be retained", !tail.isNullOrBlank())
        assertEquals(source.trim().replace(Regex("\\s+"), " "),
            (output + listOfNotNull(tail)).joinToString(" ").replace(Regex("\\s+"), " "))
    }
    @Test fun streamsLongClauseAtCommaButKeepsShortGreetingTogether() {
        val chunker = SpeechSentenceChunker(minClauseChars = 24)
        val first = chunker.appendToken("Esta es una explicación bastante larga, ")
        assertEquals(listOf("Esta es una explicación bastante larga,"), first)
        assertEquals("y esta es la continuación.", chunker.appendToken("y esta es la continuación.").single())
    }


    @Test fun defaultChunkerEmitsBoundedClausesForEarlierSpeech() {
        val chunker = SpeechSentenceChunker()
        val source = ("ORION debe poder responder con naturalidad y empezar a hablar antes " +
            "de terminar una respuesta demasiado larga. ").repeat(3)
        val emitted = chunker.appendToken(source)
        val tail = chunker.flush()
        val chunks = emitted + listOfNotNull(tail)

        assertTrue("Expected early chunks before the final flush", emitted.size >= 2)
        assertTrue("Default speech chunks must stay bounded: $chunks", chunks.all { it.length <= 96 })
        assertEquals(
            source.trim().replace(Regex("\\s+"), " "),
            chunks.joinToString(" ").replace(Regex("\\s+"), " ")
        )
    }
}
