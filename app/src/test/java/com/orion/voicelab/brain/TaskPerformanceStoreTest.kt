package com.orion.voicelab.brain

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class TaskPerformanceStoreTest {
    private lateinit var app: Context

    @Before fun setup() {
        app = ApplicationProvider.getApplicationContext()
        TaskPerformanceStore.clear(app)
    }

    @Test fun storesOnlyAggregatedTaskOutcomeAndKeepsBoundedRetention() {
        val now = 1_800_000_000_000L
        TaskPerformanceStore.record(app, TaskPerformanceObservation("turn-1", SelfImprovementTaskDomain.REASONING, true, null, 900, now), now)
        TaskPerformanceStore.record(app, TaskPerformanceObservation("turn-2", SelfImprovementTaskDomain.VOICE, true, null, 1_400, now), now)
        val rows = TaskPerformanceStore.snapshot(app, now)
        assertEquals(2, rows.size)
        assertEquals(SelfImprovementTaskDomain.REASONING, rows.first().domain)
        assertEquals(900L, rows.first().latencyMs)
        val raw = app.getSharedPreferences("orion_task_performance", 0).getString("observations", "").orEmpty()
        assertFalse(raw.contains("prompt"))
        assertFalse(raw.contains("transcript"))
        assertFalse(raw.contains("replyText"))
    }

    @Test fun updatesExistingTurnAndDropsExpiredAndFutureRows() {
        val now = 1_800_000_000_000L
        TaskPerformanceStore.record(app, TaskPerformanceObservation("same", SelfImprovementTaskDomain.REASONING, false, null, 800, now - 1), now)
        TaskPerformanceStore.record(app, TaskPerformanceObservation("same", SelfImprovementTaskDomain.CODING, true, null, 900, now), now)
        TaskPerformanceStore.record(app, TaskPerformanceObservation("expired", SelfImprovementTaskDomain.OTHER, true, null, 1, now - TaskPerformanceStore.RETENTION_MS - 1), now)
        TaskPerformanceStore.record(app, TaskPerformanceObservation("future", SelfImprovementTaskDomain.OTHER, true, null, 1, now + 1), now + 2)
        val rows = TaskPerformanceStore.snapshot(app, now)
        assertEquals(1, rows.size)
        assertEquals(SelfImprovementTaskDomain.CODING, rows.single().domain)
        assertTrue(rows.single().completed)
    }

    @Test fun storeEnforcesMaximumObservationCount() {
        val now = 1_800_000_000_000L
        repeat(TaskPerformanceStore.MAX_OBSERVATIONS + 10) { index ->
            TaskPerformanceStore.record(app, TaskPerformanceObservation("turn-$index", SelfImprovementTaskDomain.OTHER, true, null, 1, now), now)
        }
        assertEquals(TaskPerformanceStore.MAX_OBSERVATIONS, TaskPerformanceStore.snapshot(app, now).size)
    }
    @Test fun snapshotEvaluatesAggregateByDomain() {
        val now = 1_800_000_000_000L
        repeat(6) { index ->
            TaskPerformanceStore.record(
                app,
                TaskPerformanceObservation("r-$index", SelfImprovementTaskDomain.REASONING, true, null, 800, now),
                now
            )
        }
        repeat(5) { index ->
            TaskPerformanceStore.record(
                app,
                TaskPerformanceObservation("v-$index", SelfImprovementTaskDomain.VOICE, true, null, 1_200, now),
                now
            )
        }
        val snapshot = TaskPerformanceStore.evaluate(app, now)
        assertEquals(11, snapshot.totalSamples)
        assertEquals(1.0, snapshot.byDomain.getValue(SelfImprovementTaskDomain.REASONING).completionRate, 0.0001)
        assertEquals(800L, snapshot.byDomain.getValue(SelfImprovementTaskDomain.REASONING).averageLatencyMs)
    }
    @Test fun explicitRatingsJoinToCompletedTurnMetricsWithoutText() {
        val now = 1_800_000_000_000L
        repeat(6) { index ->
            val id = "turn-rated-$index"
            TaskPerformanceStore.record(
                app,
                TaskPerformanceObservation(id, SelfImprovementTaskDomain.REASONING, true, null, 900, now),
                now
            )
            ResponseFeedbackStore.record(
                app, id, helpful = index < 4, responseDurationMs = 900,
                nowMs = now, domain = SelfImprovementTaskDomain.REASONING
            )
        }
        val metrics = TaskPerformanceStore.evaluate(app, now).byDomain.getValue(SelfImprovementTaskDomain.REASONING)
        assertEquals(6, metrics.sampleCount)
        assertEquals(6, metrics.ratedCount)
        assertEquals(4, metrics.helpfulCount)
        assertEquals(2.0 / 3.0, metrics.helpfulRate!!, 0.0001)
        assertEquals(2.0 / 3.0, metrics.qualityScore, 0.0001)
        val rawPerformance = app.getSharedPreferences("orion_task_performance", 0).getString("observations", "").orEmpty()
        assertFalse(rawPerformance.contains("transcript"))
        assertFalse(rawPerformance.contains("reply"))
    }

}
