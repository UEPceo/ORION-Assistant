package com.orion.voicelab.brain

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stores explicit, local-only response feedback. Conversation text, prompts, contacts and sources
 * are deliberately never persisted by this component.
 */
enum class ResponseFeedbackReason(val label: String) {
    INACCURATE("Respuesta inexacta"),
    MISSING_CONTEXT("Faltó contexto"),
    TOO_LONG("Demasiado larga"),
    TOO_SHORT("Demasiado breve"),
    SLOW("Respuesta lenta"),
    OTHER("Otro motivo")
}

data class ResponseFeedbackEntry(
    val turnId: String,
    val helpful: Boolean,
    val recordedAtMs: Long,
    val responseDurationMs: Long,
    val reason: ResponseFeedbackReason? = null,
    val domain: SelfImprovementTaskDomain? = null
)

data class DomainFeedbackAggregate(
    val sampleCount: Int,
    val helpfulCount: Int,
    val unhelpfulCount: Int,
    val averageResponseDurationMs: Long
) {
    val helpfulRate: Double get() = if (sampleCount == 0) 0.0 else helpfulCount.toDouble() / sampleCount
}

data class UsageFeedbackSnapshot(
    val sampleCount: Int,
    val helpfulCount: Int,
    val unhelpfulCount: Int,
    val helpfulRate: Double,
    val averageResponseDurationMs: Long,
    val reasonCounts: Map<ResponseFeedbackReason, Int> = emptyMap(),
    val domainCounts: Map<SelfImprovementTaskDomain, Int> = emptyMap(),
    val domainFeedback: Map<SelfImprovementTaskDomain, DomainFeedbackAggregate> = emptyMap()
) {
    val hasEnoughFeedback: Boolean get() = sampleCount >= MINIMUM_SAMPLE_COUNT

    companion object {
        const val MINIMUM_SAMPLE_COUNT = 10
    }
}

object ResponseFeedbackStore {
    private const val PREFS = "orion_response_feedback"
    private const val KEY_ENTRIES = "entries"
    private const val MAX_ENTRIES = 100
    private const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000

    @Synchronized
    fun record(
        context: Context,
        turnId: String,
        helpful: Boolean,
        responseDurationMs: Long,
        reason: ResponseFeedbackReason? = null,
        nowMs: Long = System.currentTimeMillis(),
        domain: SelfImprovementTaskDomain? = null
    ) {
        require(turnId.isNotBlank() && turnId.length <= 128)
        val entries = readEntries(context).filter { it.turnId != turnId }.toMutableList()
        entries += ResponseFeedbackEntry(
            turnId = turnId,
            helpful = helpful,
            recordedAtMs = nowMs,
            responseDurationMs = responseDurationMs.coerceIn(0L, MAX_RESPONSE_DURATION_MS),
            reason = reason.takeUnless { helpful },
            domain = domain
        )
        persist(context, entries.filter { nowMs - it.recordedAtMs in 0..RETENTION_MS }.takeLast(MAX_ENTRIES))
    }

    @Synchronized
    fun feedbackFor(context: Context, turnId: String, nowMs: Long = System.currentTimeMillis()): Boolean? {
        val stored = readEntries(context)
        val retained = stored.filter { nowMs - it.recordedAtMs in 0..RETENTION_MS }
        if (retained.size < stored.size) persist(context, retained)
        return retained.lastOrNull { it.turnId == turnId }?.helpful
    }

    @Synchronized
    fun reasonFor(
        context: Context,
        turnId: String,
        nowMs: Long = System.currentTimeMillis()
    ): ResponseFeedbackReason? {
        val stored = readEntries(context)
        val retained = stored.filter { nowMs - it.recordedAtMs in 0..RETENTION_MS }
        if (retained.size < stored.size) persist(context, retained)
        return retained.lastOrNull { it.turnId == turnId }?.reason
    }

    @Synchronized
    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_ENTRIES).apply()
    }

    @Synchronized
    fun feedbackByTurn(context: Context, nowMs: Long = System.currentTimeMillis()): Map<String, Boolean> {
        val retained = readEntries(context).filter { nowMs - it.recordedAtMs in 0..RETENTION_MS }
        return retained.associate { it.turnId to it.helpful }
    }

    @Synchronized
    fun snapshot(context: Context, nowMs: Long = System.currentTimeMillis()): UsageFeedbackSnapshot {
        val stored = readEntries(context)
        val recent = stored.filter { nowMs - it.recordedAtMs in 0..RETENTION_MS }
        if (recent.size < stored.size) persist(context, recent)
        val helpful = recent.count { it.helpful }
        val durationSamples = recent.filter { it.responseDurationMs > 0L }
        return UsageFeedbackSnapshot(
            sampleCount = recent.size,
            helpfulCount = helpful,
            unhelpfulCount = recent.size - helpful,
            helpfulRate = if (recent.isEmpty()) 0.0 else helpful.toDouble() / recent.size,
            averageResponseDurationMs = if (durationSamples.isEmpty()) 0L
                else durationSamples.map { it.responseDurationMs }.average().toLong(),
            reasonCounts = recent.mapNotNull { it.reason }.groupingBy { it }.eachCount(),
            domainCounts = recent.mapNotNull { it.domain }.groupingBy { it }.eachCount(),
            domainFeedback = recent.filter { it.domain != null }.groupBy { it.domain!! }.mapValues { (_, rows) ->
                val durationRows = rows.filter { it.responseDurationMs > 0L }
                DomainFeedbackAggregate(
                    sampleCount = rows.size,
                    helpfulCount = rows.count { it.helpful },
                    unhelpfulCount = rows.count { !it.helpful },
                    averageResponseDurationMs = if (durationRows.isEmpty()) 0L else durationRows.map { it.responseDurationMs }.average().toLong()
                )
            }
        )
    }

    @Synchronized
    private fun readEntries(context: Context): List<ResponseFeedbackEntry> = runCatching {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, "[]") ?: "[]"
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("turnId").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val timestamp = item.optLong("recordedAtMs", -1L)
            if (timestamp < 0L) return@mapNotNull null
            ResponseFeedbackEntry(
                turnId = id,
                helpful = item.optBoolean("helpful"),
                recordedAtMs = timestamp,
                responseDurationMs = item.optLong("responseDurationMs", 0L).coerceIn(0L, MAX_RESPONSE_DURATION_MS),
                reason = item.optString("reason").takeIf { it.isNotBlank() }
                    ?.let { rawReason -> ResponseFeedbackReason.entries.firstOrNull { it.name == rawReason } },
                domain = item.optString("domain").takeIf { it.isNotBlank() }
                    ?.let { rawDomain -> SelfImprovementTaskDomain.entries.firstOrNull { it.name == rawDomain } }
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun persist(context: Context, entries: List<ResponseFeedbackEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject()
                .put("turnId", entry.turnId)
                .put("helpful", entry.helpful)
                .put("recordedAtMs", entry.recordedAtMs)
                .put("responseDurationMs", entry.responseDurationMs)
                .put("reason", entry.reason?.name ?: "")
                .put("domain", entry.domain?.name ?: ""))
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private const val MAX_RESPONSE_DURATION_MS = 10L * 60 * 1000
}
