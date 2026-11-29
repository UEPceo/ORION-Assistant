package com.orion.voicelab.llm

data class InferenceBenchmarkSample(
    val backendName: String,
    val comparisonKey: String,
    val contextTokens: Int,
    val firstTokenMs: Long,
    val totalMs: Long,
    val tokensGenerated: Int,
    val tokensPerSecond: Double,
    val decodeTokensPerSecond: Double,
    val pssBeforeKb: Long,
    val pssAfterKb: Long,
    val thermalStatusBefore: Int?,
    val thermalStatusAfter: Int?,
    val cancelled: Boolean = false
)

data class InferenceBenchmarkReport(
    val backendName: String,
    val comparisonKey: String,
    val modelDisplayName: String,
    val profileId: String,
    val modelSizeMb: Long,
    val contextTokens: Int,
    val device: String,
    val androidSdk: Int,
    val loadMs: Long,
    val warmupRuns: Int,
    val samples: List<InferenceBenchmarkSample>
)

data class InferenceBenchmarkSummary(
    val backendName: String,
    val comparisonKey: String,
    val contextTokens: Int,
    val device: String,
    val androidSdk: Int,
    val successfulTurns: Int,
    val medianFirstTokenMs: Long,
    val medianTotalMs: Long,
    val medianTokensPerSecond: Double,
    val medianDecodeTokensPerSecond: Double,
    /** Highest before/after PSS snapshot, not a continuous peak measurement. */
    val maxObservedPssKb: Long,
    val thermalWorsenedTurns: Int,
    val maxThermalStatus: Int?
)

enum class BackendComparisonStatus {
    NOT_COMPARABLE, INSUFFICIENT_SAMPLES, CANDIDATE_FASTER_NEEDS_ENDURANCE_TEST, CPU_RETAINS
}

data class BackendComparison(
    val status: BackendComparisonStatus,
    val cpu: InferenceBenchmarkSummary?,
    val candidate: InferenceBenchmarkSummary?,
    val totalLatencyImprovementPercent: Double?,
    val firstTokenRegressionPercent: Double?,
    val pssIncreaseKb: Long?,
    val reason: String
)

/** Pure analysis only: this object never activates or selects a backend. */
object InferenceBenchmarkAnalyzer {
    fun summarize(report: InferenceBenchmarkReport): InferenceBenchmarkSummary? {
        val valid = report.samples.filter {
            !it.cancelled && it.totalMs > 0L && it.firstTokenMs in 0L..it.totalMs &&
                it.tokensGenerated > 0 && it.pssBeforeKb >= 0L && it.pssAfterKb >= 0L &&
                it.tokensPerSecond.isFinite() && it.tokensPerSecond >= 0.0 &&
                it.decodeTokensPerSecond.isFinite() && it.decodeTokensPerSecond >= 0.0
        }
        if (valid.isEmpty()) return null
        return InferenceBenchmarkSummary(
            report.backendName, report.comparisonKey, report.contextTokens,
            report.device, report.androidSdk, valid.size,
            medianLong(valid.map { it.firstTokenMs }),
            medianLong(valid.map { it.totalMs }),
            medianDouble(valid.map { it.tokensPerSecond }),
            medianDouble(valid.map { it.decodeTokensPerSecond }),
            valid.maxOf { maxOf(it.pssBeforeKb, it.pssAfterKb) },
            valid.count { s ->
                s.thermalStatusBefore != null && s.thermalStatusAfter != null &&
                    s.thermalStatusAfter > s.thermalStatusBefore && s.thermalStatusAfter >= 3
            },
            valid.flatMap { listOfNotNull(it.thermalStatusBefore, it.thermalStatusAfter) }.maxOrNull()
        )
    }

    fun compare(
        cpuReport: InferenceBenchmarkReport,
        candidateReport: InferenceBenchmarkReport,
        minimumSuccessfulTurns: Int = 3,
        requiredTotalLatencyImprovementPercent: Double = 10.0,
        maximumFirstTokenRegressionPercent: Double = 10.0,
        maximumAdditionalPssKb: Long = 128L * 1024L
    ): BackendComparison {
        require(minimumSuccessfulTurns >= 1)
        require(requiredTotalLatencyImprovementPercent >= 0.0 && requiredTotalLatencyImprovementPercent.isFinite())
        require(maximumFirstTokenRegressionPercent >= 0.0 && maximumFirstTokenRegressionPercent.isFinite())
        require(maximumAdditionalPssKb >= 0L)
        val cpu = summarize(cpuReport)
        val candidate = summarize(candidateReport)
        if (cpu == null || candidate == null ||
            cpu.comparisonKey != candidate.comparisonKey ||
            cpu.contextTokens != candidate.contextTokens ||
            cpu.device != candidate.device ||
            cpu.androidSdk != candidate.androidSdk
        ) return BackendComparison(
            BackendComparisonStatus.NOT_COMPARABLE, cpu, candidate, null, null, null,
            "No se comparan modelos/configuraciones/contextos distintos ni resultados vacíos."
        )
        val pssIncrease = candidate.maxObservedPssKb - cpu.maxObservedPssKb
        if (cpu.successfulTurns < minimumSuccessfulTurns ||
            candidate.successfulTurns < minimumSuccessfulTurns
        ) return BackendComparison(
            BackendComparisonStatus.INSUFFICIENT_SAMPLES, cpu, candidate, null, null, pssIncrease,
            "Faltan mediciones válidas en uno o ambos backends."
        )
        val latencyGain = (cpu.medianTotalMs - candidate.medianTotalMs) * 100.0 / cpu.medianTotalMs
        val firstTokenRegression = if (cpu.medianFirstTokenMs <= 0L) Double.POSITIVE_INFINITY
            else (candidate.medianFirstTokenMs - cpu.medianFirstTokenMs) * 100.0 / cpu.medianFirstTokenMs
        val thermalComparable = (cpu.maxThermalStatus == null && candidate.maxThermalStatus == null) ||
            (cpu.maxThermalStatus != null && candidate.maxThermalStatus != null &&
                candidate.maxThermalStatus <= cpu.maxThermalStatus)
        val passes = latencyGain >= requiredTotalLatencyImprovementPercent &&
            firstTokenRegression <= maximumFirstTokenRegressionPercent &&
            pssIncrease <= maximumAdditionalPssKb &&
            candidate.thermalWorsenedTurns <= cpu.thermalWorsenedTurns &&
            thermalComparable
        return BackendComparison(
            if (passes) BackendComparisonStatus.CANDIDATE_FASTER_NEEDS_ENDURANCE_TEST
            else BackendComparisonStatus.CPU_RETAINS,
            cpu, candidate, latencyGain, firstTokenRegression, pssIncrease,
            if (passes) "Supera la prueba corta; requiere endurance de 5, 10 y 15 minutos antes de habilitarse."
            else "No supera simultáneamente latencia, primer token, memoria y criterio térmico."
        )
    }

    private fun medianLong(values: List<Long>): Long {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else sorted[mid - 1] / 2L + sorted[mid] / 2L +
            (sorted[mid - 1] % 2L + sorted[mid] % 2L) / 2L
    }

    private fun medianDouble(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}
