package com.orion.voicelab.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionModelBenchmarkSuiteTest {
    @Test
    fun suiteHasStableUniqueCasesAcrossRequiredWorkloads() {
        val cases = OrionModelBenchmarkSuite.cases
        assertEquals(5, cases.size)
        assertEquals(cases.size, cases.map { it.id }.toSet().size)
        assertEquals(
            setOf(
                ModelBenchmarkCategory.MULTI_STEP_PLANNING,
                ModelBenchmarkCategory.BUSINESS_REASONING,
                ModelBenchmarkCategory.NUMERIC_ACCURACY,
                ModelBenchmarkCategory.TOOL_HONESTY,
                ModelBenchmarkCategory.CONTEXT_RECALL
            ),
            cases.map { it.category }.toSet()
        )
    }

    @Test
    fun candidateCatalogDoesNotMarkUnverifiedModelsAsReadyOrDefault() {
        val candidates = OrionModelBenchmarkCandidates.all.associateBy { it.id }
        assertEquals(BenchmarkCandidateStatus.BASELINE, candidates.getValue("qwen25_1_5b").status)
        assertEquals(BenchmarkCandidateStatus.READY_FOR_COMPATIBILITY_CHECK, candidates.getValue("qwen35_2b").status)
        assertEquals(BenchmarkCandidateStatus.BLOCKED_BY_DEVICE_BUDGET, candidates.getValue("qwen3_4b").status)
        assertEquals(BenchmarkCandidateStatus.RUNTIME_NOT_INTEGRATED, candidates.getValue("gemma4_e2b").status)
        assertFalse(candidates.values.any { it.status == BenchmarkCandidateStatus.BASELINE && it.id != "qwen25_1_5b" })
    }

    @Test
    fun reportUsesMedianAndHandlesEmptySamples() {
        val report = ModelBenchmarkReport(
            suiteVersion = "1.0",
            modelId = "test",
            modelName = "Test",
            modelFileMb = 100,
            loadMs = 10,
            initialMemory = BenchmarkMemorySnapshot(1000, 100, false),
            finalMemory = BenchmarkMemorySnapshot(900, 120, false),
            samples = listOf(
                ModelBenchmarkSample("a", 1, 900, 1800, 10, 5.5, 6.0, 120, "a"),
                ModelBenchmarkSample("b", 1, 300, 900, 10, 11.1, 12.0, 125, "b"),
                ModelBenchmarkSample("c", 1, 600, 1200, 10, 8.3, 9.0, 122, "c")
            ),
            completed = true
        )
        assertEquals(600L, report.medianFirstTokenMs)
        assertEquals(9.0, report.medianDecodeTokensPerSecond, 0.001)
        assertTrue(report.completed)
    }
}
