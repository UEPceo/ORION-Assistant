package com.orion.voicelab.memory

import com.orion.voicelab.data.ChatMessage
import com.orion.voicelab.data.ChatRole
import com.orion.voicelab.data.MemoryCategory
import com.orion.voicelab.data.MemoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySelectorRetrievalQualityTest {
    @Test
    fun topicalMatchOutranksUnrelatedHighImportanceIdentityMemory() {
        val unrelated = MemoryItem(
            id = 1,
            category = MemoryCategory.IDENTITY,
            content = "El usuario prefiere que le llamen Eduardo",
            importance = 5,
            updatedAtMs = 100
        )
        val relevant = MemoryItem(
            id = 2,
            category = MemoryCategory.PROJECT,
            content = "Proyecto ORION: descarga automática de modelos",
            importance = 3,
            updatedAtMs = 50
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Cómo va el proyecto ORION y la descarga de modelos?",
            recentHistory = emptyList(),
            allMemories = listOf(unrelated, relevant),
            maxItems = 1
        )

        assertEquals(2L, selected.single().id)
    }

    @Test
    fun queryCoverageAndSpecificityPreferShortDirectMatch() {
        val broad = MemoryItem(
            id = 3,
            category = MemoryCategory.GENERAL,
            content = "El usuario trabaja en varios proyectos, utiliza aplicaciones, modelos, herramientas y sistemas de desarrollo",
            importance = 4
        )
        val direct = MemoryItem(
            id = 4,
            category = MemoryCategory.DECISION,
            content = "Decisión tomada: ORION usará descarga automática de modelos al primer inicio",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "decisión descarga automática modelos ORION primer inicio",
            recentHistory = emptyList(),
            allMemories = listOf(broad, direct),
            maxItems = 1
        )

        assertTrue(selected.isNotEmpty())
        assertEquals(4L, selected.first().id)
    }

    @Test
    fun singularAndPluralQueryFormsMatchMemory() {
        val memory = MemoryItem(
            id = 5,
            category = MemoryCategory.PROJECT,
            content = "Proyecto ORION: descarga automática del modelo al iniciar",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "descargas automáticas de modelos al iniciar ORION",
            recentHistory = emptyList(),
            allMemories = listOf(memory),
            maxItems = 1
        )

        assertEquals(5L, selected.single().id)
    }

    @Test
    fun regularAndConsonantEndingPluralFormsMatch() {
        val memory = MemoryItem(
            id = 12,
            category = MemoryCategory.DECISION,
            content = "Decisión tomada: revisar las clases y decisiones de recuperación",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "revisar clase y decision recuperación",
            recentHistory = emptyList(),
            allMemories = listOf(memory),
            maxItems = 1
        )

        assertEquals(12L, selected.single().id)
    }

    @Test
    fun shortFollowUpUsesHistoryWithoutDilutingCurrentQueryCoverage() {
        val relevant = MemoryItem(
            id = 6,
            category = MemoryCategory.PROJECT,
            content = "ORION trabaja en recuperación de memoria textual",
            importance = 3
        )
        val unrelated = MemoryItem(
            id = 7,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario prefiere respuestas breves",
            importance = 5
        )
        val history = listOf(
            ChatMessage(role = ChatRole.USER, content = "Estamos revisando la recuperación de memoria en ORION"),
            ChatMessage(role = ChatRole.ASSISTANT, content = "Ya hemos identificado el problema de relevancia")
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "continúa",
            recentHistory = history,
            allMemories = listOf(unrelated, relevant),
            maxItems = 1
        )

        assertEquals(6L, selected.single().id)
    }

    @Test
    fun explicitNegationPrefersMatchingMemoryPolarity() {
        val positive = MemoryItem(
            id = 8,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario quiere llamadas por la noche",
            importance = 4
        )
        val negative = MemoryItem(
            id = 9,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no quiere llamadas por la noche",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "No quiero llamadas por la noche",
            recentHistory = emptyList(),
            allMemories = listOf(positive, negative),
            maxItems = 1
        )

        assertEquals(9L, selected.single().id)
    }

    @Test
    fun shortFollowUpInheritsNegationFromRecentContext() {
        val positive = MemoryItem(
            id = 17,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario quiere llamadas por la noche",
            importance = 4
        )
        val negative = MemoryItem(
            id = 18,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no quiere llamadas por la noche",
            importance = 3
        )
        val history = listOf(
            ChatMessage(role = ChatRole.USER, content = "No quiero llamadas por la noche"),
            ChatMessage(role = ChatRole.ASSISTANT, content = "Entendido, respetaré esa preferencia")
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "continúa",
            recentHistory = history,
            allMemories = listOf(positive, negative),
            maxItems = 1
        )

        assertEquals(18L, selected.single().id)
    }

    @Test
    fun explicitAffirmativePreferenceAvoidsNegativeMemory() {
        val positive = MemoryItem(
            id = 10,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario prefiere llamadas por la noche",
            importance = 3
        )
        val negative = MemoryItem(
            id = 11,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no prefiere llamadas por la noche",
            importance = 5
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "Prefiero llamadas por la noche",
            recentHistory = emptyList(),
            allMemories = listOf(negative, positive),
            maxItems = 1
        )

        assertEquals(10L, selected.single().id)
    }

    @Test
    fun identityCueRecallsNameMemoryWithoutExactTokenOverlap() {
        val identity = MemoryItem(
            id = 15,
            category = MemoryCategory.IDENTITY,
            content = "El usuario prefiere que le llamen Eduardo",
            importance = 5
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Cómo me llamo?",
            recentHistory = emptyList(),
            allMemories = listOf(identity),
            maxItems = 1
        )

        assertEquals(15L, selected.single().id)
    }

    @Test
    fun preferenceCueRecallsPreferenceWithoutExactWordForm() {
        val preference = MemoryItem(
            id = 16,
            category = MemoryCategory.PREFERENCE,
            content = "Preferencia de comunicación: respuestas breves y directas",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Qué prefiero?",
            recentHistory = emptyList(),
            allMemories = listOf(preference),
            maxItems = 1
        )

        assertEquals(16L, selected.single().id)
    }

    @Test
    fun routineCueMatchesAccentNormalizedQuery() {
        val routine = MemoryItem(
            id = 19,
            category = MemoryCategory.ROUTINE,
            content = "Rutina del usuario: caminar por la mañana",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Qué hago cada mañana?",
            recentHistory = emptyList(),
            allMemories = listOf(routine),
            maxItems = 1
        )

        assertEquals(19L, selected.single().id)
    }

    @Test
    fun unrelatedMemoriesAreNotInjectedWithoutEvidence() {
        val memories = listOf(
            MemoryItem(
                id = 13,
                category = MemoryCategory.IDENTITY,
                content = "El usuario prefiere que le llamen Eduardo",
                importance = 5
            ),
            MemoryItem(
                id = 14,
                category = MemoryCategory.PROJECT,
                content = "Proyecto ORION de desarrollo de asistente",
                importance = 5
            )
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Qué opinas de esta situación?",
            recentHistory = emptyList(),
            allMemories = memories,
            maxItems = 6
        )

        assertTrue(selected.isEmpty())
    }


    @Test
    fun curatedConceptMatchRecallsMemoryWithoutSharedSurfaceWords() {
        val memory = MemoryItem(
            id = 20,
            category = MemoryCategory.PROJECT,
            content = "Proyecto de software y desarrollo móvil",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "Kotlin",
            recentHistory = emptyList(),
            allMemories = listOf(memory),
            maxItems = 1
        )

        assertEquals(20L, selected.single().id)
    }

    @Test
    fun fishingAliasConceptConnectsSurfcastingAndPescaMemory() {
        val memory = MemoryItem(
            id = 21,
            category = MemoryCategory.GENERAL,
            content = "Pesca recreativa en la costa",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "surfcasting",
            recentHistory = emptyList(),
            allMemories = listOf(memory),
            maxItems = 1
        )

        assertEquals(21L, selected.single().id)
    }

    @Test
    fun weakOneHopConceptAssociationsDoNotTriggerMemoryRecall() {
        val fishingMemory = MemoryItem(
            id = 32,
            category = MemoryCategory.GENERAL,
            content = "Pesca recreativa con surfcasting",
            importance = 5
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "meteorología",
            recentHistory = emptyList(),
            allMemories = listOf(fishingMemory),
            maxItems = 1
        )

        assertTrue(selected.isEmpty())
    }

    @Test
    fun smallRetrievalBenchmarkMeetsPrecisionAtOneTarget() {
        data class RetrievalCase(
            val query: String,
            val expectedId: Long,
            val memories: List<MemoryItem>
        )

        val cases = listOf(
            RetrievalCase(
                query = "¿Cómo va ORION?",
                expectedId = 22,
                memories = listOf(
                    MemoryItem(22, MemoryCategory.PROJECT, "Proyecto ORION: descarga de modelos", importance = 3),
                    MemoryItem(23, MemoryCategory.IDENTITY, "El usuario prefiere que le llamen Eduardo", importance = 5)
                )
            ),
            RetrievalCase(
                query = "Kotlin",
                expectedId = 24,
                memories = listOf(
                    MemoryItem(24, MemoryCategory.PROJECT, "Desarrollo de software móvil", importance = 3),
                    MemoryItem(25, MemoryCategory.GENERAL, "Receta de cocina con verduras", importance = 4)
                )
            ),
            RetrievalCase(
                query = "No quiero llamadas por la noche",
                expectedId = 26,
                memories = listOf(
                    MemoryItem(26, MemoryCategory.PREFERENCE, "El usuario no quiere llamadas por la noche", importance = 3),
                    MemoryItem(27, MemoryCategory.PREFERENCE, "El usuario quiere llamadas por la noche", importance = 5)
                )
            ),
            RetrievalCase(
                query = "¿Qué prefiero?",
                expectedId = 28,
                memories = listOf(
                    MemoryItem(28, MemoryCategory.PREFERENCE, "Preferencia de comunicación: respuestas breves", importance = 3),
                    MemoryItem(29, MemoryCategory.IDENTITY, "El usuario prefiere que le llamen Eduardo", importance = 5)
                )
            ),
            RetrievalCase(
                query = "surfcasting",
                expectedId = 30,
                memories = listOf(
                    MemoryItem(30, MemoryCategory.GENERAL, "Pesca recreativa en la costa", importance = 3),
                    MemoryItem(31, MemoryCategory.GENERAL, "Gestión de presupuestos empresariales", importance = 4)
                )
            )
        )

        val hits = cases.count { testCase ->
            MemorySelector.selectRelevantMemories(
                query = testCase.query,
                recentHistory = emptyList(),
                allMemories = testCase.memories,
                maxItems = 1
            ).firstOrNull()?.id == testCase.expectedId
        }

        assertTrue(
            "Precision@1 debe ser al menos 80%; aciertos=$hits/${cases.size}",
            hits.toDouble() / cases.size >= 0.8
        )
    }


    @Test
    fun genericFirstPersonPronounDoesNotBoostIdentityAboveRelevantMemory() {
        val identity = MemoryItem(
            id = 33,
            category = MemoryCategory.IDENTITY,
            content = "El usuario prefiere que le llamen Eduardo",
            importance = 5
        )
        val relevant = MemoryItem(
            id = 36,
            category = MemoryCategory.GENERAL,
            content = "Pesca recreativa y surfcasting en la costa",
            importance = 3
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Qué me recomiendas sobre surfcasting?",
            recentHistory = emptyList(),
            allMemories = listOf(identity, relevant),
            maxItems = 2
        )

        assertEquals(36L, selected.first().id)
    }

    @Test
    fun assistantParaphraseCannotOverrideUserPolarityOnShortFollowUp() {
        val positive = MemoryItem(
            id = 34,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario quiere llamadas por la noche",
            importance = 3
        )
        val negative = MemoryItem(
            id = 35,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no quiere llamadas por la noche",
            importance = 4
        )
        val history = listOf(
            ChatMessage(role = ChatRole.USER, content = "Quiero llamadas por la noche"),
            ChatMessage(role = ChatRole.ASSISTANT, content = "No quieres llamadas por la noche")
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "continúa",
            recentHistory = history,
            allMemories = listOf(negative, positive),
            maxItems = 1
        )

        assertEquals(34L, selected.single().id)
    }

    @Test
    fun interrogativePreferenceQueryDoesNotActivatePositivePolarity() {
        assertTrue(!MemoryTextSimilarity.hasExplicitAffirmation("¿Qué prefiero?"))
        assertTrue(!MemoryTextSimilarity.hasExplicitNegation("¿Qué no quiero?"))
        assertTrue(MemoryTextSimilarity.hasExplicitAffirmation("Prefiero llamadas por la noche"))
    }

    @Test
    fun neutralPreferenceRecallRanksLatestContradictoryPreferenceFirst() {
        val oldPositive = MemoryItem(
            id = 41,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario prefiere llamadas por la noche",
            importance = 5,
            updatedAtMs = 100
        )
        val currentNegative = MemoryItem(
            id = 42,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no quiere llamadas por la noche",
            importance = 2,
            updatedAtMs = 200
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Qué prefiero sobre las llamadas por la noche?",
            recentHistory = emptyList(),
            allMemories = listOf(oldPositive, currentNegative),
            maxItems = 2
        )

        assertEquals(42L, selected.first().id)
    }

    @Test
    fun explicitPreferenceStatementStillOverridesRecencyConflictRanking() {
        val oldPositive = MemoryItem(
            id = 43,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario prefiere llamadas por la noche",
            importance = 5,
            updatedAtMs = 200
        )
        val currentNegative = MemoryItem(
            id = 44,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no quiere llamadas por la noche",
            importance = 3,
            updatedAtMs = 300
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "Prefiero llamadas por la noche",
            recentHistory = emptyList(),
            allMemories = listOf(currentNegative, oldPositive),
            maxItems = 1
        )

        assertEquals(43L, selected.single().id)
    }

    @Test
    fun equalTimestampPreferenceConflictUsesNewestRecordIdAsDeterministicTieBreaker() {
        val now = 1_800_000_000_000L
        val olderPositive = MemoryItem(
            id = 61,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario prefiere llamadas por la noche",
            importance = 5,
            updatedAtMs = now
        )
        val newerNegative = MemoryItem(
            id = 62,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no quiere llamadas por la noche",
            importance = 2,
            updatedAtMs = now
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Qué prefiero sobre las llamadas por la noche?",
            recentHistory = emptyList(),
            allMemories = listOf(olderPositive, newerNegative),
            maxItems = 1,
            nowMs = now
        )

        assertEquals(62L, selected.single().id)
    }

    @Test
    fun recencyDoesNotOverrideUnrelatedPreferenceTopics() {
        val olderCommunicationPreference = MemoryItem(
            id = 45,
            category = MemoryCategory.PREFERENCE,
            content = "Preferencia de comunicación: respuestas breves y directas",
            importance = 5,
            updatedAtMs = 100
        )
        val newerCallPreference = MemoryItem(
            id = 46,
            category = MemoryCategory.PREFERENCE,
            content = "El usuario no quiere llamadas por la noche",
            importance = 2,
            updatedAtMs = 500
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "¿Qué prefiero?",
            recentHistory = emptyList(),
            allMemories = listOf(newerCallPreference, olderCommunicationPreference),
            maxItems = 1
        )

        assertEquals(45L, selected.single().id)
    }

    @Test
    fun charBudgetStillBoundsSelectedContext() {
        val memories = (1..5).map { index ->
            MemoryItem(
                id = index.toLong(),
                category = MemoryCategory.GENERAL,
                content = "Memoria relevante $index con contenido suficientemente largo para ocupar presupuesto",
                importance = 5
            )
        }

        val selected = MemorySelector.selectRelevantMemories(
            query = "memoria relevante contenido",
            recentHistory = emptyList(),
            allMemories = memories,
            maxItems = 5,
            maxTotalChars = 100
        )

        assertTrue(selected.size < memories.size)
        assertTrue(selected.sumOf { it.category.label.length + it.content.length + 6 } <= 100)
    }
    @Test
    fun freshnessPriorHelpsNewerProjectMemoryButCannotReplaceTopicality() {
        val now = 1_800_000_000_000L
        val stale = MemoryItem(
            id = 51,
            category = MemoryCategory.PROJECT,
            content = "Proyecto ORION: recuperación de memoria textual",
            importance = 5,
            updatedAtMs = now - 240L * 24L * 60L * 60L * 1000L
        )
        val fresh = MemoryItem(
            id = 52,
            category = MemoryCategory.PROJECT,
            content = "Proyecto ORION: recuperación de memoria textual",
            importance = 3,
            updatedAtMs = now - 2L * 24L * 60L * 60L * 1000L
        )
        val unrelatedFresh = MemoryItem(
            id = 53,
            category = MemoryCategory.PROJECT,
            content = "Proyecto unrelated: diseño de interfaz",
            importance = 5,
            updatedAtMs = now
        )

        val selected = MemorySelector.selectRelevantMemories(
            query = "ORION recuperación memoria textual",
            recentHistory = emptyList(),
            allMemories = listOf(stale, fresh, unrelatedFresh),
            maxItems = 1,
            nowMs = now
        )

        assertEquals(52L, selected.single().id)
    }

    @Test
    fun unknownOrFutureMemoryTimestampsAreNeutral() {
        val now = 1_800_000_000_000L
        assertEquals(0.0, MemorySelector.freshnessBonus(MemoryCategory.PROJECT, 0L, now), 0.0)
        assertEquals(0.0, MemorySelector.freshnessBonus(MemoryCategory.PROJECT, now + 1L, now), 0.0)
    }

    @Test
    fun durableIdentityAndGeneralMemoriesDoNotDecay() {
        val now = 1_800_000_000_000L
        val old = now - 900L * 24L * 60L * 60L * 1000L
        assertEquals(0.0, MemorySelector.freshnessBonus(MemoryCategory.IDENTITY, old, now), 0.0)
        assertEquals(0.0, MemorySelector.freshnessBonus(MemoryCategory.GENERAL, old, now), 0.0)
    }

    @Test
    fun identityMemoryRequiresAnIdentityCueOrDirectTopicalEvidence() {
        val identity = MemoryItem(
            id = 54,
            category = MemoryCategory.IDENTITY,
            content = "El usuario prefiere que le llamen Eduardo",
            importance = 5
        )

        val unrelated = MemorySelector.selectRelevantMemories(
            query = "¿Qué opinas de esta situación?",
            recentHistory = emptyList(),
            allMemories = listOf(identity),
            maxItems = 1
        )
        val direct = MemorySelector.selectRelevantMemories(
            query = "¿Cómo me llamo?",
            recentHistory = emptyList(),
            allMemories = listOf(identity),
            maxItems = 1
        )

        assertTrue(unrelated.isEmpty())
        assertEquals(54L, direct.single().id)
    }

}
