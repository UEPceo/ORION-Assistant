package com.orion.voicelab.brain

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Bounded local store for task outcomes. Never accepts or persists prompts, replies, files or transcript. */
object TaskPerformanceStore {
    private const val PREFS = "orion_task_performance"
    private const val KEY_ROWS = "observations"
    const val MAX_OBSERVATIONS = 250
    const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000

    @Synchronized
    fun record(context: Context, observation: TaskPerformanceObservation, nowMs: Long = System.currentTimeMillis()) {
        require(nowMs >= 0L && observation.recordedAtMs <= nowMs)
        val rows = read(context).filterNot { it.turnId == observation.turnId }.toMutableList()
        rows += observation
        persist(context, rows.filter { nowMs - it.recordedAtMs in 0..RETENTION_MS }.takeLast(MAX_OBSERVATIONS))
    }

    @Synchronized
    fun snapshot(context: Context, nowMs: Long = System.currentTimeMillis()): List<TaskPerformanceObservation> {
        require(nowMs >= 0L)
        val rows = read(context)
        val retained = rows.filter { nowMs - it.recordedAtMs in 0..RETENTION_MS }
            .distinctBy { it.turnId }.takeLast(MAX_OBSERVATIONS)
        if (retained.size != rows.size) persist(context, retained)
        return retained
    }

    fun evaluate(context: Context, nowMs: Long = System.currentTimeMillis()): SelfImprovementSnapshot {
        val feedbackByTurn = ResponseFeedbackStore.feedbackByTurn(context, nowMs)
        val ratedObservations = snapshot(context, nowMs).map { observation ->
            observation.copy(explicitlyHelpful = feedbackByTurn[observation.turnId])
        }
        return SelfImprovementEngine.evaluate(ratedObservations, nowMs)
    }

    @Synchronized
    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ROWS).apply()
    }

    @Synchronized
    private fun read(context: Context): List<TaskPerformanceObservation> = runCatching {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ROWS, "[]") ?: "[]"
        val json = JSONArray(raw)
        (0 until json.length()).mapNotNull { index ->
            val item = json.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("turnId").takeIf { it.isNotBlank() && it.length <= 128 } ?: return@mapNotNull null
            val domain = item.optString("domain").takeIf { it.isNotBlank() }
                ?.let { name -> SelfImprovementTaskDomain.entries.firstOrNull { it.name == name } }
                ?: return@mapNotNull null
            val time = item.optLong("recordedAtMs", -1L)
            val latency = item.optLong("latencyMs", 0L)
            if (time < 0L || latency < 0L) return@mapNotNull null
            TaskPerformanceObservation(
                turnId = id,
                domain = domain,
                completed = item.optBoolean("completed", false),
                explicitlyHelpful = null,
                latencyMs = latency.coerceAtMost(MAX_LATENCY_MS),
                recordedAtMs = time
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun persist(context: Context, rows: List<TaskPerformanceObservation>) {
        val array = JSONArray()
        rows.forEach { row ->
            array.put(JSONObject()
                .put("turnId", row.turnId)
                .put("domain", row.domain.name)
                .put("completed", row.completed)
                .put("latencyMs", row.latencyMs.coerceIn(0L, MAX_LATENCY_MS))
                .put("recordedAtMs", row.recordedAtMs))
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ROWS, array.toString()).apply()
    }

    private const val MAX_LATENCY_MS = 24L * 60 * 60 * 1000
}
