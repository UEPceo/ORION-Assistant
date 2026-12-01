package com.orion.voicelab.brain

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ResponseFeedbackStoreTest {
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("orion_response_feedback", 0).edit().clear().commit()
    }

    @Test
    fun explicitFeedbackIsStoredLocallyAndAggregatedWithoutConversationText() {
        val now = 1_800_000_000_000L
        repeat(10) { index ->
            ResponseFeedbackStore.record(app, "turn-$index", helpful = index < 6, responseDurationMs = 800L, nowMs = now)
        }

        val snapshot = ResponseFeedbackStore.snapshot(app, now)

        assertEquals(10, snapshot.sampleCount)
        assertEquals(6, snapshot.helpfulCount)
        assertEquals(4, snapshot.unhelpfulCount)
        assertEquals(0.6, snapshot.helpfulRate, 0.0001)
        assertEquals(800L, snapshot.averageResponseDurationMs)
        assertTrue(snapshot.hasEnoughFeedback)
        val raw = app.getSharedPreferences("orion_response_feedback", 0).getString("entries", "").orEmpty()
        assertFalse(raw.contains("prompt"))
        assertFalse(raw.contains("conversation text"))
    }

    @Test
    fun sameTurnFeedbackUpdatesInsteadOfInflatingSampleCount() {
        val now = 1_800_000_000_000L
        ResponseFeedbackStore.record(app, "turn-1", helpful = true, responseDurationMs = 500L, nowMs = now)
        ResponseFeedbackStore.record(app, "turn-1", helpful = false, responseDurationMs = 700L, nowMs = now + 1)

        val snapshot = ResponseFeedbackStore.snapshot(app, now + 1)

        assertEquals(1, snapshot.sampleCount)
        assertEquals(0, snapshot.helpfulCount)
        assertEquals(1, snapshot.unhelpfulCount)
        assertEquals(false, ResponseFeedbackStore.feedbackFor(app, "turn-1", now + 1))
    }

    @Test
    fun negativeFeedbackReasonIsPersistedAndAggregated() {
        val now = 1_800_000_000_000L
        ResponseFeedbackStore.record(
            app, "turn-reason", helpful = false, responseDurationMs = 900L,
            reason = ResponseFeedbackReason.MISSING_CONTEXT, nowMs = now
        )
        assertEquals(ResponseFeedbackReason.MISSING_CONTEXT, ResponseFeedbackStore.reasonFor(app, "turn-reason", now))
        assertEquals(1, ResponseFeedbackStore.snapshot(app, now).reasonCounts[ResponseFeedbackReason.MISSING_CONTEXT])
        ResponseFeedbackStore.record(app, "turn-reason", helpful = true, responseDurationMs = 900L, nowMs = now + 1)
        assertNull(ResponseFeedbackStore.reasonFor(app, "turn-reason", now + 1))
        assertTrue(ResponseFeedbackStore.snapshot(app, now + 1).reasonCounts.isEmpty())
    }

    @Test
    fun userCanDeleteAllStoredFeedback() {
        val now = 1_800_000_000_000L
        ResponseFeedbackStore.record(app, "turn-1", helpful = true, responseDurationMs = 400L, nowMs = now)
        ResponseFeedbackStore.clear(app)
        assertEquals(0, ResponseFeedbackStore.snapshot(app, now).sampleCount)
        assertNull(ResponseFeedbackStore.feedbackFor(app, "turn-1"))
    }

    @Test
    fun oldFeedbackIsExcludedFromThirtyDaySnapshot() {
        val now = 1_800_000_000_000L
        ResponseFeedbackStore.record(app, "old", helpful = true, responseDurationMs = 400L, nowMs = now - 31L * 24 * 60 * 60 * 1000)
        assertEquals(0, ResponseFeedbackStore.snapshot(app, now).sampleCount)
        val raw = app.getSharedPreferences("orion_response_feedback", 0).getString("entries", "[]").orEmpty()
        assertFalse(raw.contains("old"))
        assertNull(ResponseFeedbackStore.feedbackFor(app, "unknown", now))
    }
    @Test
    fun feedbackCanBeAggregatedByTaskDomainWithoutStoringRequestText() {
        val now = 1_800_000_000_000L
        repeat(5) { index ->
            ResponseFeedbackStore.record(
                app, "reason-$index", helpful = index < 3, responseDurationMs = 700L + index,
                domain = SelfImprovementTaskDomain.REASONING, nowMs = now
            )
        }
        repeat(3) { index ->
            ResponseFeedbackStore.record(
                app, "voice-$index", helpful = false, responseDurationMs = 1_100L,
                domain = SelfImprovementTaskDomain.VOICE, nowMs = now
            )
        }
        val snapshot = ResponseFeedbackStore.snapshot(app, now)
        val reasoning = snapshot.domainFeedback.getValue(SelfImprovementTaskDomain.REASONING)
        val voice = snapshot.domainFeedback.getValue(SelfImprovementTaskDomain.VOICE)
        assertEquals(5, reasoning.sampleCount)
        assertEquals(3, reasoning.helpfulCount)
        assertEquals(0.6, reasoning.helpfulRate, 0.001)
        assertEquals(3, voice.sampleCount)
        assertEquals(0, voice.helpfulCount)
        assertEquals(1_100L, voice.averageResponseDurationMs)
        assertEquals(8, snapshot.sampleCount)
        val raw = app.getSharedPreferences("orion_response_feedback", 0).getString("entries", "").orEmpty()
        assertFalse(raw.contains("requestText"))
        assertFalse(raw.contains("transcript"))
    }

}
