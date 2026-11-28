package com.orion.voicelab.memory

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
}
