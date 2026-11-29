package com.orion.voicelab.data

/**
 * Decides when idle conversational models should be released after Android reports memory pressure.
 * A running call or inference always takes precedence over reclamation.
 */
object ModelMemoryPressurePolicy {
    fun shouldReleaseModels(
        trimLevel: Int,
        availableRamMb: Long,
        lowMemory: Boolean,
        callActive: Boolean,
        inferenceActive: Boolean,
        anyModelLoaded: Boolean
    ): Boolean {
        if (!anyModelLoaded || callActive || inferenceActive) return false

        val runningLow = trimLevel == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            trimLevel == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        val backgroundPressure = trimLevel >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        return lowMemory || availableRamMb < MIN_AVAILABLE_RAM_MB || runningLow || backgroundPressure
    }

    const val MIN_AVAILABLE_RAM_MB = 700L
}
