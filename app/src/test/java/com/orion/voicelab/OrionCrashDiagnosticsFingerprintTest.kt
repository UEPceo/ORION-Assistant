package com.orion.voicelab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class OrionCrashDiagnosticsFingerprintTest {
    @Test
    fun fingerprintIsStableForTheSameFailureOrigin() {
        val first = IllegalStateException("message contains private user data").apply {
            stackTrace = arrayOf(StackTraceElement("com.orion.Engine", "runTurn", "Engine.kt", 42))
        }
        val second = IllegalStateException("a different message").apply {
            stackTrace = arrayOf(StackTraceElement("com.orion.Engine", "runTurn", "Engine.kt", 42))
        }

        assertEquals(
            OrionCrashDiagnostics.failureFingerprint(first),
            OrionCrashDiagnostics.failureFingerprint(second)
        )
    }

    @Test
    fun fingerprintChangesWhenTheFailureOriginChanges() {
        val first = IllegalStateException().apply {
            stackTrace = arrayOf(StackTraceElement("com.orion.Engine", "runTurn", "Engine.kt", 42))
        }
        val second = IllegalStateException().apply {
            stackTrace = arrayOf(StackTraceElement("com.orion.Audio", "writePcm", "Audio.kt", 18))
        }

        assertNotEquals(
            OrionCrashDiagnostics.failureFingerprint(first),
            OrionCrashDiagnostics.failureFingerprint(second)
        )
    }
}
