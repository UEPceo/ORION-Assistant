package com.orion.voicelab.memory

import com.orion.voicelab.data.ChatRole
import com.orion.voicelab.data.EpisodeEvidence
import com.orion.voicelab.data.EpisodicType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodicMemorySelectorTest {
    @Test
    fun discriminativeTermsOutrankGenericHighOverlapEpisode() {
        val generic = (1..6).map { index ->
            EpisodeEvidence(
                conversationId = index.toLong(),
                conversationTitle = "General $index",
                role = ChatRole.USER,
                text = "Hablamos de memoria local y datos en ORION.",
                timestampMs = index * 1_000L
            )
        }
        val specific = EpisodeEvidence(
            conversationId = 99L,
            conversationTitle = "Privacidad cifrada",
            role = ChatRole.USER,
            text = "Acordamos cifrado de memoria local para proteger los datos.",
            timestampMs = 500L
        )
        val selected = EpisodicMemorySelector.select(
            "memoria local datos cifrado",
            generic + specific,
            maxResults = 4
        )
        assertEquals(99L, selected.first().conversationId)
    }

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

    @Test
    fun groupsNearbyMessagesAndClassifiesTheEpisodeWithoutChangingTheirSource() {
        val messages = listOf(
            EpisodeEvidence(44L, "Proyecto", ChatRole.USER, "Hemos decidido mantener el almacenamiento local.", 1_000L),
            EpisodeEvidence(44L, "Proyecto", ChatRole.ASSISTANT, "De acuerdo, mantendremos el almacenamiento local cifrado.", 2_000L),
            EpisodeEvidence(44L, "Proyecto", ChatRole.USER, "También debemos revisar la migración del almacenamiento local.", 3_000L),
            EpisodeEvidence(45L, "Otro tema", ChatRole.USER, "Prefiero respuestas breves y directas.", 4_000L)
        )
        val grouped = EpisodicMemorySelector.groupIntoEpisodes(messages)
        assertEquals(2, grouped.map { it.episodeId }.distinct().size)
        val projectEpisode = grouped.filter { it.conversationId == 44L }
        assertEquals(3, projectEpisode.size)
        assertTrue(projectEpisode.all { it.episodeType == EpisodicType.DECISION })
        assertTrue(projectEpisode.all { it.episodeMessageCount == 3 })
        assertEquals(setOf(ChatRole.USER, ChatRole.ASSISTANT), projectEpisode.map { it.role }.toSet())
        assertEquals(EpisodicType.PREFERENCE, grouped.single { it.conversationId == 45L }.episodeType)
    }

    @Test
    fun shortAcknowledgementBridgesTwoMessagesOnTheSameTopic() {
        val messages = listOf(
            EpisodeEvidence(46L, "Memoria", ChatRole.USER, "Debemos revisar la memoria episódica de ORION.", 1_000L),
            EpisodeEvidence(46L, "Memoria", ChatRole.ASSISTANT, "Vale, perfecto.", 2_000L),
            EpisodeEvidence(46L, "Memoria", ChatRole.USER, "La memoria episódica necesita mejores criterios de recuperación.", 3_000L)
        )

        val grouped = EpisodicMemorySelector.groupIntoEpisodes(messages)

        assertEquals(1, grouped.map { it.episodeId }.distinct().size)
        assertEquals(3, grouped.size)
        assertTrue(grouped.all { it.episodeMessageCount == 3 })
    }

    @Test
    fun normalizedYesAcknowledgementBridgesTheSameTopic() {
        val messages = listOf(
            EpisodeEvidence(48L, "Conversación", ChatRole.USER, "Debemos revisar la memoria episódica.", 1_000L),
            EpisodeEvidence(48L, "Conversación", ChatRole.ASSISTANT, "Sí.", 2_000L),
            EpisodeEvidence(48L, "Conversación", ChatRole.USER, "La memoria episódica necesita mejores criterios.", 3_000L)
        )

        val grouped = EpisodicMemorySelector.groupIntoEpisodes(messages)

        assertEquals(1, grouped.map { it.episodeId }.distinct().size)
        assertEquals(3, grouped.size)
        assertTrue(grouped.all { it.episodeMessageCount == 3 })
    }

    @Test
    fun acknowledgementDoesNotBridgeUnrelatedTopics() {
        val messages = listOf(
            EpisodeEvidence(47L, "Conversación", ChatRole.USER, "Debemos revisar la memoria episódica.", 1_000L),
            EpisodeEvidence(47L, "Conversación", ChatRole.ASSISTANT, "De acuerdo.", 2_000L),
            EpisodeEvidence(47L, "Conversación", ChatRole.USER, "La receta necesita más verduras.", 3_000L)
        )

        val grouped = EpisodicMemorySelector.groupIntoEpisodes(messages)

        assertEquals(2, grouped.map { it.episodeId }.distinct().size)
        assertEquals(2, grouped.single { it.text.contains("memoria episódica") }.episodeMessageCount)
        assertEquals(1, grouped.single { it.text.contains("receta") }.episodeMessageCount)
    }

    @Test
    fun startsANewEpisodeAfterThirtyMinutes() {
        val messages = listOf(
            EpisodeEvidence(8L, "Conversación", ChatRole.USER, "Prefiero el modo sin conexión.", 1_000L),
            EpisodeEvidence(8L, "Conversación", ChatRole.USER, "Prefiero el modo con conexión.", 1_900_001L)
        )
        val grouped = EpisodicMemorySelector.groupIntoEpisodes(messages)
        assertEquals(2, grouped.map { it.episodeId }.distinct().size)
    }

    @Test
    fun retrievesWeatherEpisodeThroughCuratedSemanticAliasWithoutClaimingLexicalCoverage() {
        val episode = EpisodeEvidence(
            conversationId = 31L,
            conversationTitle = "Previsión",
            role = ChatRole.USER,
            text = "Mañana habrá viento fuerte en la costa.",
            timestampMs = 1_000L
        )
        val selected = EpisodicMemorySelector.select("meteorología", listOf(episode))
        assertEquals(31L, selected.single().conversationId)
        assertEquals(0.0, selected.single().queryCoverage, 0.001)
        assertEquals(1.0, selected.single().semanticCoverage, 0.001)
        assertTrue("concept:weather" in selected.single().matchedTerms)
    }

    @Test
    fun mixedLexicalAndSemanticQueryCanRetrieveCuratedAliasEvidence() {
        val episode = EpisodeEvidence(
            conversationId = 36L,
            conversationTitle = "Previsión en la costa",
            role = ChatRole.USER,
            text = "Mañana habrá viento fuerte en la costa.",
            timestampMs = 2_000L
        )
        val selected = EpisodicMemorySelector.select(
            "¿Qué hablamos sobre meteorología en la costa?",
            listOf(episode)
        )

        assertEquals(36L, selected.single().conversationId)
        assertTrue(selected.single().queryCoverage > 0.0)
        assertTrue(selected.single().semanticCoverage >= 0.5)
        assertTrue(selected.single().text.contains("viento fuerte"))
    }

    @Test
    fun explicitNegativeRecallDoesNotSelectAffirmativeOnlyEpisode() {
        val affirmative = EpisodeEvidence(
            conversationId = 32L,
            conversationTitle = "Envío",
            role = ChatRole.USER,
            text = "Decidimos enviar el informe a la oficina.",
            timestampMs = 1_000L
        )
        assertTrue(EpisodicMemorySelector.select("¿Qué decidimos no enviar?", listOf(affirmative)).isEmpty())
    }

    @Test
    fun explicitNegativeRecallExcludesAffirmativeMessagesFromSameEpisode() {
        val negative = EpisodeEvidence(
            conversationId = 37L,
            conversationTitle = "Decisión de envío",
            role = ChatRole.USER,
            text = "Decidimos no enviar el informe a la oficina.",
            timestampMs = 1_000L,
            episodeId = "mixed-decision"
        )
        val affirmative = EpisodeEvidence(
            conversationId = 37L,
            conversationTitle = "Decisión de envío",
            role = ChatRole.USER,
            text = "Decidimos enviar el contrato a la oficina.",
            timestampMs = 2_000L,
            episodeId = "mixed-decision"
        )

        val selected = EpisodicMemorySelector.select(
            "¿Qué decidimos no enviar?",
            listOf(negative, affirmative)
        )

        assertEquals(1, selected.size)
        assertTrue(selected.single().text.contains("no enviar"))
        assertTrue(!selected.single().text.contains("contrato"))
    }

    @Test
    fun explicitNegativeRecallKeepsOriginalNegativeMessage() {
        val negative = EpisodeEvidence(
            conversationId = 33L,
            conversationTitle = "Envío",
            role = ChatRole.USER,
            text = "Decidimos no enviar el informe a la oficina.",
            timestampMs = 1_000L
        )
        val selected = EpisodicMemorySelector.select("¿Qué decidimos no enviar?", listOf(negative))
        assertEquals(33L, selected.single().conversationId)
        assertTrue(selected.single().text.contains("no enviar"))
    }

    @Test
    fun equalTimestampSplitEpisodesReceiveUniqueIds() {
        val messages = listOf(
            EpisodeEvidence(34L, "Dos temas", ChatRole.USER, "Hablamos de meteorología local.", 5_000L),
            EpisodeEvidence(34L, "Dos temas", ChatRole.USER, "Revisamos programación Kotlin.", 5_000L)
        )
        val grouped = EpisodicMemorySelector.groupIntoEpisodes(messages)
        assertEquals(2, grouped.map { it.episodeId }.distinct().size)
    }

    @Test
    fun selectorCapsReturnedMessagesPerEpisodeAtThree() {
        val messages = (1..5).map { n ->
            EpisodeEvidence(35L, "Memoria", ChatRole.USER, "Decisión sobre memoria local número $n.", n * 1_000L)
        }
        val grouped = EpisodicMemorySelector.groupIntoEpisodes(messages)
        val selected = EpisodicMemorySelector.select("decisión memoria local", grouped, maxResults = 1)
        assertTrue(selected.size <= 3)
        assertTrue(selected.all { it.episodeMessageCount == 5 })
    }
    @Test
    fun decisionIntentRanksDecisionEpisodeAboveOtherMatchingTypes() {
        val preference = EpisodeEvidence(
            71L, "Preferencia", ChatRole.USER, "ORION memoria local cifrada.",
            1_000L, episodeType = EpisodicType.PREFERENCE
        )
        val decision = EpisodeEvidence(
            72L, "Decisión", ChatRole.USER, "ORION memoria local cifrada.",
            2_000L, episodeType = EpisodicType.DECISION
        )
        val result = EpisodicMemorySelector.select("¿Qué decisión tomamos sobre ORION memoria local cifrada?", listOf(preference, decision))
        assertEquals(72L, result.first().conversationId)
    }

    @Test
    fun recentIntentRanksNewerMatchingEpisodeFirstWithoutChangingDefaultRanking() {
        val older = EpisodeEvidence(
            81L, "Antiguo", ChatRole.USER, "ORION memoria local cifrada.",
            1_000L, episodeType = EpisodicType.DECISION
        )
        val newer = EpisodeEvidence(
            82L, "Reciente", ChatRole.USER, "ORION memoria local cifrada.",
            9_000L, episodeType = EpisodicType.DECISION
        )
        val result = EpisodicMemorySelector.select("¿Qué hablamos recientemente sobre ORION memoria local cifrada?", listOf(older, newer))
        assertEquals(82L, result.first().conversationId)
    }

    @Test
    fun resolvesAnaphoricDecisionRecallUsingEpisodeIntentAndKeepsProvenance() {
        val unrelated = EpisodeEvidence(
            91L, "Preferencia", ChatRole.USER,
            "Prefiero que ORION mantenga el almacenamiento completamente local.",
            9_000L, episodeType = EpisodicType.PREFERENCE
        )
        val decision = EpisodeEvidence(
            92L, "Decisión de privacidad", ChatRole.USER,
            "Decidimos que ORION no enviará conversaciones privadas a servidores externos.",
            8_000L, episodeType = EpisodicType.DECISION
        )
        val result = EpisodicMemorySelector.select(
            "¿Qué decidimos sobre eso?",
            listOf(unrelated, decision)
        )
        assertEquals(1, result.size)
        assertEquals(92L, result.single().conversationId)
        assertTrue(result.single().text.contains("no enviará conversaciones privadas"))
        assertTrue("intent:decision" in result.single().matchedTerms)
        assertEquals(0.0, result.single().queryCoverage, 0.001)
    }

    @Test
    fun anaphoricRecallWithoutExplicitIntentDoesNotGuessAnEpisodeType() {
        val decision = EpisodeEvidence(
            93L, "Decisión", ChatRole.USER,
            "Decidimos mantener la memoria cifrada.",
            8_000L, episodeType = EpisodicType.DECISION
        )
        assertTrue(
            EpisodicMemorySelector.select("¿Qué hablamos sobre aquello?", listOf(decision)).isEmpty()
        )
    }


}
