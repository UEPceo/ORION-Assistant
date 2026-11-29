package com.orion.voicelab.memory

import com.orion.voicelab.data.ChatRole
import com.orion.voicelab.data.EpisodeEvidence
import com.orion.voicelab.data.EpisodicType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodicRelationshipSelectorTest {
    private fun episode(
        id: String,
        text: String,
        time: Long,
        type: EpisodicType
    ) = EpisodeEvidence(
        conversationId = time,
        conversationTitle = id,
        role = ChatRole.USER,
        text = text,
        timestampMs = time,
        episodeId = id,
        episodeType = type
    )

    @Test
    fun linksSameTopicAcrossConversationsWithoutMergingEvidence() {
        val earlier = episode("a", "Acordamos mantener la memoria local cifrada.", 100L, EpisodicType.DECISION)
        val later = episode("b", "La memoria local cifrada debe conservar su historial.", 200L, EpisodicType.GENERAL)

        val links = EpisodicRelationshipSelector.findRelationships(listOf(later, earlier))

        assertEquals(1, links.size)
        assertEquals("a", links.single().earlierEpisodeId)
        assertEquals("b", links.single().laterEpisodeId)
        assertEquals(EpisodicRelationshipSelector.RelationshipType.SAME_TOPIC, links.single().type)
        assertEquals("Acordamos mantener la memoria local cifrada.", links.single().earlierEvidence.single().text)
        assertEquals("La memoria local cifrada debe conservar su historial.", links.single().laterEvidence.single().text)
        assertTrue(links.single().timestampOrderVerified)
    }

    @Test
    fun marksPreferenceEvolutionAsPossibleOnlyWhenLaterEvidenceHasChangeMarker() {
        val earlier = episode("a", "Prefiero respuestas breves y directas.", 100L, EpisodicType.PREFERENCE)
        val later = episode("b", "Ahora prefiero respuestas breves con más contexto.", 200L, EpisodicType.PREFERENCE)

        val link = EpisodicRelationshipSelector.findRelationships(listOf(earlier, later)).single()

        assertEquals(EpisodicRelationshipSelector.RelationshipType.POSSIBLE_PREFERENCE_CHANGE, link.type)
        assertTrue(link.laterEvidence.single().text.contains("Ahora"))
    }

    @Test
    fun doesNotInferChangeFromDifferentStatementsWithoutExplicitMarker() {
        val earlier = episode("a", "Prefiero respuestas breves y directas.", 100L, EpisodicType.PREFERENCE)
        val later = episode("b", "Prefiero respuestas breves con ejemplos.", 200L, EpisodicType.PREFERENCE)

        val link = EpisodicRelationshipSelector.findRelationships(listOf(earlier, later)).single()

        assertEquals(EpisodicRelationshipSelector.RelationshipType.SAME_TOPIC, link.type)
    }

    @Test
    fun doesNotLinkEpisodesOnlyBecauseTheyShareBroadDomainConcept() {
        val fishing = episode("a", "Quiero mejorar mis aparejos.", 100L, EpisodicType.GENERAL)
        val weather = episode("b", "El viento afecta a la jornada.", 200L, EpisodicType.GENERAL)

        assertTrue(EpisodicRelationshipSelector.findRelationships(listOf(fishing, weather)).isEmpty())
    }

    @Test
    fun ignoresOutOfOrderEvidenceAndKeepsSourceMessages() {
        val older = episode("a", "La memoria local conserva decisiones importantes.", 300L, EpisodicType.GENERAL)
        val newer = episode("b", "La memoria local conserva preferencias importantes.", 200L, EpisodicType.GENERAL)

        val links = EpisodicRelationshipSelector.findRelationships(listOf(older, newer))

        assertEquals(1, links.size)
        assertEquals("b", links.single().earlierEpisodeId)
        assertEquals("a", links.single().laterEpisodeId)
        assertTrue(links.single().timestampOrderVerified)
    }
}
