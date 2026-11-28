package com.orion.voicelab.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTextSimilarityTest {
    @Test
    fun negatedAndPositivePreferenceAreNotDuplicates() {
        assertFalse(
            MemoryTextSimilarity.isNearDuplicate(
                "El usuario prefiere que no le llame por la mañana",
                "El usuario prefiere que le llame por la mañana"
            )
        )
    }

    @Test
    fun withAndWithoutAreNotCollapsed() {
        assertFalse(
            MemoryTextSimilarity.isNearDuplicate(
                "Quiero salir sin coche",
                "Quiero salir con coche"
            )
        )
    }

    @Test
    fun explicitNeverIsNotCollapsedWithPositiveStatement() {
        assertFalse(
            MemoryTextSimilarity.isNearDuplicate(
                "Nunca quiero llamadas por la noche",
                "Quiero llamadas por la noche"
            )
        )
    }

    @Test
    fun accentAndFormattingVariantsRemainDuplicates() {
        assertTrue(
            MemoryTextSimilarity.isNearDuplicate(
                "Prefiero café por la mañana",
                "Prefiero cafe por la manana"
            )
        )
    }
}
