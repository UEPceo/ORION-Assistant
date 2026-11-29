package com.orion.voicelab.memory

import com.orion.voicelab.data.ChatMessage
import com.orion.voicelab.data.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextHistoryBudgetTest {
    @Test
    fun oversizedLatestTurnIsTailClippedWithinHardBudget() {
        val history = listOf(
            ChatMessage(ChatRole.USER, "Earlier context"),
            ChatMessage(ChatRole.ASSISTANT, "Earlier answer"),
            ChatMessage(ChatRole.USER, "x".repeat(500) + " pregunta final")
        )

        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = history,
            maxMessages = 10,
            maxChars = 100
        )

        assertEquals(1, selected.size)
        assertTrue(selected.single().content.startsWith("…"))
        assertTrue(selected.single().content.endsWith("pregunta final"))
        assertTrue(selected.sumOf { it.content.length + 16 } <= 100)
    }

    @Test
    fun systemMessagesAreExcludedAndNewestMessagesAreRetained() {
        val history = listOf(
            ChatMessage(ChatRole.SYSTEM, "system"),
            ChatMessage(ChatRole.USER, "first"),
            ChatMessage(ChatRole.ASSISTANT, "second"),
            ChatMessage(ChatRole.USER, "latest")
        )

        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = history,
            maxMessages = 2,
            maxChars = 1_000
        )

        assertEquals(listOf("second", "latest"), selected.map { it.content })
        assertFalse(selected.any { it.role == ChatRole.SYSTEM })
    }

    @Test
    fun budgetSmallerThanMessageOverheadReturnsNoMessages() {
        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = listOf(ChatMessage(ChatRole.USER, "question")),
            maxMessages = 4,
            maxChars = 16
        )

        assertTrue(selected.isEmpty())
    }
}
