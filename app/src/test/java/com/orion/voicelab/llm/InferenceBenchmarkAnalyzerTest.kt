package com.orion.voicelab.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceBenchmarkAnalyzerTest {
    private fun report(
        backend: String,
        key: String = "qwen-1.5b-int8-chatml-v1",
        context: Int = 2048,
        total: List<Long> = listOf(1000, 980, 1020),
        first: List<Long> = listOf(300, 290, 310),
        pss: Long = 500_000L,
        device: String = "Test device",
        thermalBefore: Int? = 0,
        thermalAfter: Int? = 0
    ) = InferenceBenchmarkReport(
        backendName = backend,
        comparisonKey = key,
        modelDisplayName = "Benchmark model",
        profileId = "test",
        modelSizeMb = 1000,
        contextTokens = context,
        device = device,
        androidSdk = 35,
        loadMs = 500,
        warmupRuns = 1,
        samples = total.indices.map { index ->
            InferenceBenchmarkSample(
                backendName = backend,
                comparisonKey = key,
                contextTokens = context,
                firstTokenMs = first[index],
                totalMs = total[index],
                tokensGenerated = 100,
                tokensPerSecond = 100_000.0 / total[index],
                decodeTokensPerSecond = 80.0,
                pssBeforeKb = pss - 1000,
                pssAfterKb = pss,
                thermalStatusBefore = thermalBefore,
                thermalStatusAfter = thermalAfter
            )
        }
    )

    @Test fun summaryUsesMediansAndReportsObservedPss() {
        val summary = InferenceBenchmarkAnalyzer.summarize(
            report("CPU", total = listOf(1000, 900, 1100), first = listOf(300, 200, 400), pss = 510_000)
        )!!
        assertEquals(1000L, summary.medianTotalMs)
        assertEquals(300L, summary.medianFirstTokenMs)
        assertEquals(510_000L, summary.maxObservedPssKb)
        assertEquals(3, summary.successfulTurns)
    }

    @Test fun candidateMustMatchModelConfigurationAndContext() {
        val differentModel = InferenceBenchmarkAnalyzer.compare(
            report("CPU"), report("GPU", key = "different-model")
        )
        assertEquals(BackendComparisonStatus.NOT_COMPARABLE, differentModel.status)
        val differentContext = InferenceBenchmarkAnalyzer.compare(
            report("CPU"), report("GPU", context = 4096)
        )
        assertEquals(BackendComparisonStatus.NOT_COMPARABLE, differentContext.status)
        val differentDevice = InferenceBenchmarkAnalyzer.compare(
            report("CPU"), report("GPU", device = "Other device")
        )
        assertEquals(BackendComparisonStatus.NOT_COMPARABLE, differentDevice.status)
    }

    @Test fun fasterCandidateIsOnlyMarkedForEnduranceTesting() {
        val cpu = report("CPU", total = listOf(2000, 2050, 1950), first = listOf(400, 410, 390), pss = 500_000)
        val gpu = report("GPU", total = listOf(1500, 1550, 1450), first = listOf(420, 430, 410), pss = 550_000)
        val result = InferenceBenchmarkAnalyzer.compare(cpu, gpu)
        assertEquals(BackendComparisonStatus.CANDIDATE_FASTER_NEEDS_ENDURANCE_TEST, result.status)
        assertTrue(result.totalLatencyImprovementPercent!! >= 10.0)
    }

    @Test fun memoryRegressionKeepsCpuAsPreferredBackend() {
        val cpu = report("CPU", total = listOf(2000, 2050, 1950), pss = 500_000)
        val gpu = report("GPU", total = listOf(1400, 1450, 1350), pss = 700_000)
        val result = InferenceBenchmarkAnalyzer.compare(cpu, gpu, maximumAdditionalPssKb = 100_000)
        assertEquals(BackendComparisonStatus.CPU_RETAINS, result.status)
    }

    @Test fun thermalWorseningBlocksShortRunCandidate() {
        val cpu = report("CPU", total = listOf(2000, 2050, 1950))
        val gpu = report("GPU", total = listOf(1400, 1450, 1350), thermalBefore = 0, thermalAfter = 3)
        val result = InferenceBenchmarkAnalyzer.compare(cpu, gpu)
        assertEquals(BackendComparisonStatus.CPU_RETAINS, result.status)
    }

    @Test fun persistentlyHotCandidateDoesNotPassThermalGate() {
        val cpu = report("CPU", total = listOf(2000, 2050, 1950), thermalBefore = 1, thermalAfter = 1)
        val gpu = report("GPU", total = listOf(1400, 1450, 1350), thermalBefore = 4, thermalAfter = 4)
        val result = InferenceBenchmarkAnalyzer.compare(cpu, gpu)
        assertEquals(BackendComparisonStatus.CPU_RETAINS, result.status)
    }

    @Test fun malformedTimingAndResourceSamplesAreExcluded() {
        val base = report("CPU")
        val malformed = base.samples.mapIndexed { index, sample ->
            when (index) {
                0 -> sample.copy(firstTokenMs = sample.totalMs + 1)
                1 -> sample.copy(pssAfterKb = -1)
                else -> sample.copy(tokensPerSecond = Double.NaN)
            }
        }
        assertNull(InferenceBenchmarkAnalyzer.summarize(base.copy(samples = malformed)))
    }

    @Test fun negativeOrNonFiniteComparisonThresholdsAreRejected() {
        assertTrue(runCatching {
            InferenceBenchmarkAnalyzer.compare(report("CPU"), report("GPU"), requiredTotalLatencyImprovementPercent = -1.0)
        }.isFailure)
        assertTrue(runCatching {
            InferenceBenchmarkAnalyzer.compare(report("CPU"), report("GPU"), maximumFirstTokenRegressionPercent = Double.NaN)
        }.isFailure)
        assertTrue(runCatching {
            InferenceBenchmarkAnalyzer.compare(report("CPU"), report("GPU"), maximumAdditionalPssKb = -1)
        }.isFailure)
    }

    @Test fun firstTokenCannotExceedTotalGenerationTime() {
        val invalid = report("CPU").copy(samples = report("CPU").samples.map { it.copy(firstTokenMs = it.totalMs + 10) })
        assertNull(InferenceBenchmarkAnalyzer.summarize(invalid))
    }

    @Test fun cancelledMeasurementsAreExcluded() {
        val invalid = report("CPU").copy(samples = report("CPU").samples.map { it.copy(cancelled = true) })
        assertNull(InferenceBenchmarkAnalyzer.summarize(invalid))
    }
}
