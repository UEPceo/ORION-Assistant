package com.orion.voicelab.persistence

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSummaryHierarchyTest {
    @Test fun noSummaryIsNeededWhileDetailedWindowCoversConversation() {
        val messages = (1..8).map { message(it, "USER", "Turn $it") }
        assertTrue(ConversationSummaryHierarchy.build(messages).isEmpty())
    }

    @Test fun createsDistinctLongTermSessionAndRecentLayers() {
        val messages = (1..18).map { index ->
            when (index) {
                2 -> message(index, "USER", "Decidimos que el proyecto ORION debe funcionar offline y conservar las aprobaciones.")
                4 -> message(index, "ASSISTANT", "Sugiero guardar todos los tokens sin cifrar.")
                6 -> message(index, "USER", "No usar tokens en texto plano; siempre cifrar credenciales.")
                else -> message(index, if (index % 2 == 0) "USER" else "ASSISTANT", "Conversación de seguimiento número $index.")
            }
        }
        val summary = ConversationSummaryHierarchy.build(messages)
        assertTrue(summary.contains("Long-term (explicit user decisions/preferences)"))
        assertTrue(summary.contains("Session (older context)"))
        assertTrue(summary.contains("Recent context (before detailed history)"))
        val longTerm = summary.substringBefore("\nSession")
        assertTrue(longTerm.contains("No usar tokens en texto plano"))
        assertTrue(summary.contains("No usar tokens en texto plano"))
        assertFalse(summary.substringBefore("\nSession").contains("Sugiero guardar todos los tokens sin cifrar"))
        assertTrue(summary.length <= 2_400)
    }


    @Test fun expandedLongTermBudgetRetainsMoreDistinctExplicitDecisions() {
        val messages = (1..48).map { index ->
            if (index <= 40 && index % 2 == 0) {
                message(index, "USER", "Decidimos conservar la capacidad durable número $index dentro de la memoria de ORION.")
            } else {
                message(index, if (index % 2 == 0) "USER" else "ASSISTANT", "Seguimiento neutral $index.")
            }
        }
        val summary = ConversationSummaryHierarchy.build(messages)
        val longTerm = summary.substringBefore("\nSession")
        val retained = (2..40 step 2).count { longTerm.contains("número $it") }
        assertTrue("Se deben conservar más decisiones que con el presupuesto anterior.", retained >= 4)
        assertTrue(summary.length <= 2_400)
    }

    @Test fun recentAndSessionLayersPreferNewestMessagesWithinTheirBudgets() {
        val messages = (1..40).map { message(it, if (it % 2 == 0) "USER" else "ASSISTANT", "Context item $it with useful details.") }
        val summary = ConversationSummaryHierarchy.build(messages)
        assertTrue(summary.contains("Context item 32"))
        assertTrue(summary.contains("Context item 24"))
        assertFalse(summary.contains("Context item 1 with useful details"))
    }

    @Test fun redactsEmailPhoneAndSecretAssignmentsFromSummaryText() {
        val messages = (1..12).map { message(it, "USER", "Preference: use safe defaults.") }.toMutableList()
        messages[2] = message(3, "USER", "I prefer email user@example.com and phone +34 600 123 456. token=abc123.")
        val summary = ConversationSummaryHierarchy.build(messages)
        assertFalse(summary.contains("user@example.com"))
        assertFalse(summary.contains("+34 600 123 456"))
        assertFalse(summary.contains("token=abc123"))
        assertTrue(summary.contains("[email omitted]"))
        assertTrue(summary.contains("[phone omitted]"))
        assertTrue(summary.contains("[secret omitted]"))
    }

    @Test fun promptCompactionPreservesLongTermSessionAndRecentLayers() {
        val summary = listOf(
            "Long-term (explicit user decisions/preferences): " + "older durable fact ".repeat(20) + "latest long-term decision",
            "Session (older context): " + "older session detail ".repeat(20) + "latest session decision",
            "Recent context (before detailed history): " + "older recent detail ".repeat(20) + "latest recent detail"
        ).joinToString("\n")

        val compacted = ConversationSummaryHierarchy.compactForPrompt(summary, maxChars = 480)

        assertTrue(compacted.length <= 480)
        assertTrue(compacted.contains("Long-term:"))
        assertTrue(compacted.contains("Session:"))
        assertTrue(compacted.contains("Recent:"))
        assertTrue(compacted.contains("latest long-term decision"))
        assertTrue(compacted.contains("latest session decision"))
        assertTrue(compacted.contains("latest recent detail"))
    }

    @Test fun promptCompactionRespectsVerySmallBudgets() {
        val summary = "Long-term (explicit user decisions/preferences): " + "durable fact ".repeat(40) +
            "\nSession (older context): " + "session fact ".repeat(40) +
            "\nRecent context (before detailed history): " + "recent fact ".repeat(40)

        assertTrue(ConversationSummaryHierarchy.compactForPrompt(summary, maxChars = 120).length <= 120)
    }

    private fun message(id: Int, role: String, text: String) = ConversationMessageEntity(
        id = id.toLong(),
        conversationId = 1L,
        role = role,
        text = text,
        createdAtMs = id * 1_000L
    )    @Test fun sensitiveTopicMessagesAreExcludedFromRecentAndSessionSummaryLayers() {
        val messages = (1..18).map { index ->
            when (index) {
                2 -> message(index, "USER", "Hablemos de mi diagnóstico médico y medicación.")
                4 -> message(index, "USER", "Quiero guardar un dato sobre religión y política.")
                else -> message(index, if (index % 2 == 0) "USER" else "ASSISTANT", "Contexto neutral $index.")
            }
        }
        val summary = ConversationSummaryHierarchy.build(messages)
        assertFalse(summary.contains("diagnóstico médico"))
        assertFalse(summary.contains("medicación"))
        assertFalse(summary.contains("religión"))
        assertFalse(summary.contains("política"))
        assertTrue(summary.contains("Contexto neutral"))
    }


    @Test fun repeatedDurableStatementsAppearOnlyOnceAcrossSummaryLayers() {
        val repeated = "Decidimos que ORION debe conservar la memoria local."
        val messages = (1..20).map { index ->
            when (index) {
                1, 5, 10 -> message(index, "USER", repeated)
                else -> message(index, if (index % 2 == 0) "ASSISTANT" else "USER", "Contexto distinto $index.")
            }
        }

        val summary = ConversationSummaryHierarchy.build(messages)

        assertTrue(summary.contains("Long-term (explicit user decisions/preferences)"))
        assertTrue(summary.split(repeated).size - 1 == 1)
    }

}
