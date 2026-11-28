package com.orion.voicelab.memory

import com.orion.voicelab.data.ChatRole
import com.orion.voicelab.data.EpisodeEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodicMemorySelectorTest {
    @Test
    fun retrievesVerbatimEpisodeWithConversationAndSpeakerProvenance() {
        val expected = EpisodeEvidence(
            conversationId = 12L,
            conversationTitle = "Decisión sobre ORION",
            role = ChatRole.USER,
            text = "Decidimos mantener la memoria local cifrada y no enviar conversaciones a servidores externos.",
            timestampMs = 1_700_000_000_000L
        )
        val distractor = EpisodeEvidence(
            conversationId = 13L,
            conversationTitle = "Plan de interfaz",
            role = ChatRole.ASSISTANT,
            text = "La interfaz tendrá botones de navegación y un panel de ajustes.",
            timestampMs = 1_700_000_100_000L
        )

        val selected = EpisodicMemorySelector.select(
            "¿Qué decidimos sobre memoria local cifrada?",
            listOf(distractor, expected),
            maxResults = 2
        )

        assertEquals(12L, selected.first().conversationId)
        assertEquals(ChatRole.USER, selected.first().role)
        assertTrue(selected.first().text.contains("no enviar conversaciones"))
        assertTrue(selected.first().queryCoverage >= 0.5)
    }

    @Test
    fun doesNotInventEvidenceWhenNoMeaningfulTermsOverlap() {
        val episodes = listOf(
            EpisodeEvidence(
                conversationId = 1L,
                conversationTitle = "Receta",
                role = ChatRole.USER,
                text = "Preparé una receta de verduras para la cena.",
                timestampMs = 100L
            )
        )

        assertTrue(EpisodicMemorySelector.select("¿Qué acordamos sobre la base de datos?", episodes).isEmpty())
    }

    @Test
    fun keepsAssistantStatementsMarkedAsAssistantEvidence() {
        val episode = EpisodeEvidence(
            conversationId = 4L,
            conversationTitle = "Revisión técnica",
            role = ChatRole.ASSISTANT,
            text = "La migración de base de datos se ejecutó correctamente.",
            timestampMs = 500L
        )

        val selected = EpisodicMemorySelector.select("migración base de datos", listOf(episode))

        assertEquals(ChatRole.ASSISTANT, selected.single().role)
        assertEquals(4L, selected.single().conversationId)
    }

    @Test
    fun negationRemainsPartOfTheMatchedEpisodeEvidence() {
        val episode = EpisodeEvidence(
            conversationId = 21L,
            conversationTitle = "Privacidad",
            role = ChatRole.USER,
            text = "Decidimos no enviar conversaciones privadas a servicios externos.",
            timestampMs = 900L
        )

        val selected = EpisodicMemorySelector.select(
            "¿Qué decidimos no enviar a servicios externos?",
            listOf(episode)
        )

        assertEquals(21L, selected.single().conversationId)
        assertTrue("no" in selected.single().matchedTerms)
    }

    @Test
    fun returnsEmptyForGenericQueriesWithoutDiscriminativeTerms() {
        val episode = EpisodeEvidence(
            conversationId = 5L,
            conversationTitle = "General",
            role = ChatRole.USER,
            text = "Hablamos de una tarea pendiente.",
            timestampMs = 500L
        )

        assertTrue(EpisodicMemorySelector.select("¿Qué pasó?", listOf(episode)).isEmpty())
    }
}
