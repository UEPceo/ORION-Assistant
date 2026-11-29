package com.orion.voicelab.memory

import com.orion.voicelab.data.ChatMessage
import com.orion.voicelab.data.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextHistoryBudgetTest {
    @Test
    fun oversizedLatestUserTurnIsPreservedWholeAndOlderContextIsDropped() {
        val latestText = "x".repeat(500) + " pregunta final"
        val history = listOf(
            ChatMessage(ChatRole.USER, "Earlier context"),
            ChatMessage(ChatRole.ASSISTANT, "Earlier answer"),
            ChatMessage(ChatRole.USER, latestText)
        )

        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = history,
            maxMessages = 10,
            maxChars = 100
        )

        assertEquals(1, selected.size)
        assertEquals(latestText, selected.single().content)
        assertTrue(selected.single().content.endsWith("pregunta final"))
    }

    @Test
    fun priorHistoryFitsBudgetAndCurrentUserTurnIsRetained() {
        val history = listOf(
            ChatMessage(ChatRole.SYSTEM, "system"),
            ChatMessage(ChatRole.USER, "first"),
            ChatMessage(ChatRole.ASSISTANT, "second"),
            ChatMessage(ChatRole.USER, "latest")
        )

        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = history,
            maxMessages = 3,
            maxChars = 100
        )

        assertEquals(listOf("first", "second", "latest"), selected.map { it.content })
        assertFalse(selected.any { it.role == ChatRole.SYSTEM })
        val priorHistoryChars = selected.dropLast(1).sumOf { it.content.length + 16 }
        assertTrue(priorHistoryChars <= 100)
    }

    @Test
    fun currentUserTurnIsRetainedWhenItConsumesTheEntireBudget() {
        val latestText = "question".repeat(20)
        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = listOf(
                ChatMessage(ChatRole.ASSISTANT, "older answer"),
                ChatMessage(ChatRole.USER, latestText)
            ),
            maxMessages = 4,
            maxChars = 16
        )

        assertEquals(listOf(latestText), selected.map { it.content })
    }

    @Test
    fun currentUserTurnIsRetainedWhenHistoryBudgetIsZero() {
        val latestText = "current question"
        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = listOf(
                ChatMessage(ChatRole.ASSISTANT, "older answer"),
                ChatMessage(ChatRole.USER, latestText)
            ),
            maxMessages = 4,
            maxChars = 0
        )

        assertEquals(listOf(latestText), selected.map { it.content })
    }

    @Test
    fun systemOnlyHistoryReturnsNoMessages() {
        val selected = ContextPromptBuilder.trimHistoryToBudget(
            history = listOf(ChatMessage(ChatRole.SYSTEM, "system")),
            maxMessages = 4,
            maxChars = 100
        )

        assertTrue(selected.isEmpty())
    }
}
