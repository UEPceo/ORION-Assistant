package com.orion.voicelab

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Debug
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * On-device crash, process-exit and memory-pressure diagnostics.
 * Logs remain in app-private storage and are included in the exported device report.
 */
object OrionCrashDiagnostics {
    private val installed = AtomicBoolean(false)
    private val writeLock = Any()
    private val processSessionId = UUID.randomUUID().toString().take(8)
    private val eventSequence = AtomicLong(0L)

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(appContext, "FATAL", "Uncaught exception on thread ${sanitizeDiagnosticLabel(thread.name)}", error)
            previous?.uncaughtException(thread, error)
        }
        record(appContext, "INFO", "Crash diagnostics installed")
    }

    /**
     * Reads Android's historical process-exit records once per newly observed exit.
     * Available from API 30; older Android versions continue using the uncaught handler.
     */
    fun recordHistoricalProcessExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return

        runCatching {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastRecordedTimestamp = prefs.getLong(KEY_LAST_EXIT_TIMESTAMP, 0L)
            val exits = appContext.getSystemService(Context.ACTIVITY_SERVICE)
                .let { it as android.app.ActivityManager }
                .getHistoricalProcessExitReasons(appContext.packageName, 0, MAX_EXIT_RECORDS)

            var newestTimestamp = lastRecordedTimestamp
            exits.orEmpty()
                .filter { it.timestamp > lastRecordedTimestamp }
                .sortedBy { it.timestamp }
                .forEach { exit ->
                    val timestamp = SimpleDateFormat(
                        "yyyy-MM-dd HH:mm:ss.SSS",
                        Locale.US
                    ).format(Date(exit.timestamp))
                    val trace = readTrace(exit)
                    val details = buildString {
                        append("process=${exit.processName}")
                        append(" reason=${exit.reason} (${reasonLabel(exit.reason)})")
                        append(" status=${exit.status}")
                        append(" importance=${exit.importance}")
                        append(" pss=${exit.pss}KB")
                        append(" rss=${exit.rss}KB")
                        // Android descriptions are free-form and may contain private data; omit them.
                        append(" timestamp=$timestamp")
                        if (trace.isNotBlank()) {
                            appendLine()
                            append("nativeTrace:\n")
                            append(trace)
                        } else {
                            append(" nativeTrace=unavailable")
                        }
                    }
                    record(appContext, "PROCESS_EXIT", details)
                    newestTimestamp = maxOf(newestTimestamp, exit.timestamp)
                }

            if (newestTimestamp > lastRecordedTimestamp) {
                prefs.edit().putLong(KEY_LAST_EXIT_TIMESTAMP, newestTimestamp).apply()
            }
        }.onFailure {
            record(context.applicationContext, "WARN", "Unable to read historical process exits", it)
        }
    }

    private fun readTrace(exit: ApplicationExitInfo): String {
        return runCatching {
            val input = exit.traceInputStream ?: return ""
            input.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var remaining = MAX_TRACE_BYTES
                while (remaining > 0) {
                    val count = stream.read(buffer, 0, minOf(buffer.size, remaining))
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    remaining -= count
                }
                sanitizeNativeTrace(output.toString(Charsets.UTF_8.name())).takeLast(MAX_TRACE_CHARS)
            }
        }.getOrDefault("")
    }

    private fun reasonLabel(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "UNKNOWN"
    }

    /** Records a bounded startup-stage breadcrumb so abrupt native exits can be localized. */
    fun recordStartupStage(context: Context, component: String, stage: String) {
        record(
            context.applicationContext,
            "STARTUP",
            "component=${sanitizeDiagnosticLabel(component)} stage=${sanitizeDiagnosticLabel(stage)}"
        )
    }

    /** Records allowlisted voice metrics only; transcript text and audio samples are never stored. */
    fun recordVoiceEvent(context: Context, event: String, details: String = "") {
        val safeEvent = sanitizeVoiceEventName(event)
        val safeDetails = sanitizeVoiceEventDetails(details)
        record(context.applicationContext, "VOICE", "event=$safeEvent $safeDetails".trim())
    }

    internal fun sanitizeVoiceEventName(event: String): String =
        event.takeIf {
            it in setOf(
                "model_load", "audio_effect_capabilities", "capture_started",
                "transcript_ready", "capture_stopped", "asr_error",
                "conversation_turn_stage"
            )
        } ?: "other"

    internal fun sanitizeVoiceEventDetails(details: String): String {
        val allowedKeys = setOf(
            "moonshine_ms", "silero_vad_ms", "source", "session_id",
            "aec_available", "ns_available", "aec_attached", "ns_attached",
            "audio_ms", "decode_ms", "characters", "turn", "stage",
            "samples", "sample_rate", "segments", "state", "history_messages",
            "tokens", "cancelled", "synth_ms", "pcm_chunks", "completed",
            "tts_ms", "audio_ms_total", "elapsed_ms", "first_token_ms",
            "timeout_ms", "turn_id", "llm_text_empty", "error_type", "interrupt_source", "call_active", "session_valid", "generation_current", "playback_failed"
        )
        val allowedStages = setOf(
            "turn_started", "vad_segment_ready", "asr_started", "asr_completed", "asr_failed",
            "audio_capture_started", "audio_capture_failed", "audio_capture_stopped",
            "audio_capture_start_rejected",
            "user_turn_commit_started", "user_turn_commit_completed", "user_turn_persistence_timeout",
            "user_turn_persistence_failed", "llm_started",
            "llm_completed", "llm_generation_cancelled", "llm_output_empty", "voice_barge_in",
            "assistant_text_ready", "assistant_commit_started", "assistant_commit_completed",
            "assistant_reply_empty", "tts_sentence_started", "tts_first_pcm_written",
            "tts_sentence_completed", "tts_no_pcm_output", "tts_pipeline_completed",
            "tts_pipeline_timeout", "listening_resumed", "turn_failed", "asr_empty_ignored",
            "llm_pipeline_started", "llm_context_started", "llm_context_completed", "llm_context_failed",
            "llm_generation_started", "llm_first_token", "llm_generation_completed", "llm_generation_failed", "llm_generation_timeout", "interrupt_requested",
            "llm_stream_fallback_used",
            "answer_verification_started", "answer_verification_completed",
            "answer_verification_failed", "answer_verification_fallback",
            "tts_text_enqueued", "tts_text_enqueue_failed", "tts_text_empty_after_cleanup",
            "tts_synthesis_started", "tts_synthesis_failed", "tts_playback_write_failed",
            "tts_audio_session_started", "tts_pcm_write_rejected",
            "tts_playback_finish_requested", "audio_playback_started", "audio_playback_stopped",
            "tts_no_playback_session", "tts_pipeline_degraded", "assistant_persistence_timeout",
            "assistant_persistence_failed", "turn_cancelled"
        )
        return details.replace(';', ' ').split(Regex("\\s+")).mapNotNull { token ->
            val separator = token.indexOf('=')
            if (separator <= 0 || separator == token.lastIndex) return@mapNotNull null
            val key = token.substring(0, separator)
            val value = token.substring(separator + 1)
            val validValue = when (key) {
                "source" -> value == "VOICE_RECOGNITION"
                "interrupt_source" -> value == "voice" || value == "manual"
                "state" -> value == "speaking" || value == "processing"
                "session_id", "turn", "moonshine_ms", "silero_vad_ms", "audio_ms",
                "decode_ms", "characters", "samples", "sample_rate", "segments",
                "history_messages", "tokens", "synth_ms", "pcm_chunks", "tts_ms",
                "audio_ms_total", "elapsed_ms", "first_token_ms", "timeout_ms", "turn_id" ->
                    value.matches(Regex("\\d{1,12}"))
                "error_type" -> value.matches(Regex("[A-Za-z0-9_.$]{1,60}"))
                "aec_available", "ns_available", "aec_attached", "ns_attached",
                "cancelled", "completed", "llm_text_empty", "call_active", "session_valid", "generation_current", "playback_failed" ->
                    value == "true" || value == "false"
                "stage" -> value in allowedStages
                else -> false
            }
            if (key !in allowedKeys || !validValue) null else "$key=$value"
        }.joinToString(" ").take(500)
    }

    /** Records a recoverable runtime error with safe identifiers and a bounded technical cause summary. */
    fun recordOperationalError(
        context: Context,
        eventId: String,
        component: String,
        message: String,
        error: Throwable? = null
    ) {
        record(
            context.applicationContext,
            "ERROR",
            "eventId=${sanitizeDiagnosticLabel(eventId)} component=${sanitizeDiagnosticLabel(component)} cause=omitted",
            error
        )
    }

    /**
     * Persists a privacy-safe failure trace linked to its conversation turn.
     * The fingerprint is stable for the same exception origin; exception messages and
     * user content are deliberately excluded because native/library errors can echo input.
     */
    fun recordVoiceFailure(
        context: Context,
        turnId: Long,
        component: String,
        error: Throwable
    ) {
        val safeComponent = sanitizeDiagnosticLabel(component, 40)
        val fingerprint = failureFingerprint(error)
        val safeErrorType = sanitizeDiagnosticLabel(error.javaClass.name, 120)
        val safeSummary = formatThrowableWithoutMessages(error)
        record(
            context.applicationContext,
            "VOICE_FAILURE",
            "eventId=VF-T${turnId}-${fingerprint.take(10)} turn=$turnId component=$safeComponent " +
                "errorType=$safeErrorType fingerprint=$fingerprint\n$safeSummary"
        )
    }

    /**
     * Defense-in-depth redaction for human-readable exports and supervised proposals.
     * Structured event fields are already allowlisted; this also scrubs secrets accidentally
     * echoed by third-party SDK/network exceptions before they reach an export.
     */
    fun sanitizeDiagnosticExportText(input: String): String {
        var safe = input.take(8_192)
        val patterns = listOf(
            Regex("(?i)(authorization\\s*[:=]\\s*bearer\\s+)[^\\s,;]+"),
            Regex("(?i)(\\bbearer\\s+)[A-Za-z0-9._~+/-]{12,}"),
            Regex("(?i)([?&](?:access_token|refresh_token|api_key|apikey|token|client_secret)=)[^&\\s]+"),
            Regex("(?i)(fish[_-]?audio[_-]?(?:api[_-]?)?key|social[_-]?(?:broker[_-]?)?(?:access[_-]?)?token|social[_-]?(?:broker[_-]?)?(?:api[_-]?)?key|api[_-]?key|access[_-]?token|refresh[_-]?token|session[_-]?token|client[_-]?secret|secret|password|credential)(\\s*[:=]\\s*)[\\\"']?[^\\s,;\\\"']+")
        )
        patterns.forEach { pattern ->
            safe = pattern.replace(safe) { match ->
                if (match.groupValues.size > 2 && match.groupValues[2].isNotEmpty()) {
                    match.groupValues[1] + match.groupValues[2] + "[REDACTED]"
                } else {
                    match.groupValues[1] + "[REDACTED]"
                }
            }
        }
        safe = Regex("(?i)\\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|ya29\\.[A-Za-z0-9._-]{20,}|sk-[A-Za-z0-9_-]{20,})\\b")
            .replace(safe, "[REDACTED_CREDENTIAL]")
        safe = Regex("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b")
            .replace(safe, "[REDACTED_JWT]")
        return safe
    }

    /** Labels are identifiers, never free-form diagnostic text. */
    internal fun sanitizeDiagnosticLabel(value: String, maxLength: Int = 60): String =
        value.takeIf { it.matches(Regex("[A-Za-z0-9_.$<>-]{1,120}")) }
            ?.take(maxLength.coerceIn(1, 120))
            ?: "unknown"

    /** Keeps only native/managed stack-frame-shaped lines from OS-provided traces. */
    internal fun sanitizeNativeTrace(trace: String): String =
        trace.lineSequence()
            .filter { line ->
                line.matches(Regex("""\s*#\d+\s+pc\s+[0-9a-fA-F]+\s+[^\r\n]{1,240}""")) ||
                    line.matches(Regex("""\s*at\s+[A-Za-z0-9_.$]+\([^\r\n]{1,160}:\d+\)\s*"""))
            }
            .take(MAX_NATIVE_TRACE_LINES)
            .joinToString("\n") { it.trim().take(240) }

    /** Exception messages are intentionally excluded: libraries may echo transcripts, URLs or secrets. */
    internal fun formatThrowableWithoutMessages(error: Throwable): String {
        val chain = generateSequence(error as Throwable?) { it.cause }
            .take(MAX_CAUSE_DEPTH)
            .map { sanitizeDiagnosticLabel(it.javaClass.name, 120) }
            .toList()
        val frames = error.stackTrace.take(MAX_FAILURE_FRAMES).joinToString("\n") { frame ->
            "${sanitizeDiagnosticLabel(frame.className, 120)}#${sanitizeDiagnosticLabel(frame.methodName, 80)}:${frame.lineNumber}"
        }
        return buildString {
            append("exceptionTypes=")
            append(chain.joinToString("->"))
            if (frames.isNotBlank()) {
                append("\nstackTop:\n")
                append(frames)
            }
        }.take(MAX_THROWABLE_SUMMARY_CHARS)
    }

    internal fun failureFingerprint(error: Throwable): String {
        val origin = error.stackTrace.firstOrNull()
        val signature = buildString {
            append(error.javaClass.name)
            append('|')
            append(origin?.className.orEmpty())
            append('#')
            append(origin?.methodName.orEmpty())
            append('|')
            append(error.cause?.javaClass?.name.orEmpty())
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(signature.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    /** Adds a bounded event with a stable component/category label and optional trace correlation. */
    fun recordEvent(
        context: Context,
        severity: String = "INFO",
        category: String,
        event: String,
        component: String = category,
        message: String = "",
        error: Throwable? = null,
        traceId: String? = null
    ) {
        val safeSeverity = severity.takeIf { it in ALLOWED_SEVERITIES } ?: "INFO"
        val safeCategory = sanitizeDiagnosticLabel(category, 40)
        val safeEvent = sanitizeDiagnosticLabel(event, 60)
        val safeComponent = sanitizeDiagnosticLabel(component, 60)
        val safeTrace = traceId?.let { sanitizeDiagnosticLabel(it, 80) } ?: "-"
        // The free-form message parameter remains for source compatibility but is never persisted.
        record(
            context.applicationContext,
            safeSeverity,
            "event=$safeEvent category=$safeCategory component=$safeComponent trace=$safeTrace message=omitted",
            error
        )
    }

    /** Breadcrumb labels only; never pass transcript or private user content. */
    fun recordBreadcrumb(context: Context, component: String, event: String, message: String = "") {
        recordEvent(context, "TRACE", component, event, component, message = "")
    }

    fun newTraceId(prefix: String = "TR"): String =
        prefix.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(12) +
            "-" + System.currentTimeMillis().toString(36) + "-" + UUID.randomUUID().toString().take(6)

    /** Returns a bounded tail of the private diagnostic log for local self-diagnosis. */
    fun readRecentDiagnostics(context: Context, maxChars: Int = 6_000): String {
        if (maxChars <= 0) return ""
        return runCatching {
            val dir = context.applicationContext.filesDir
            val backup = File(dir, "orion_diagnostics.log.1")
            val file = File(dir, "orion_diagnostics.log")
            buildString {
                if (backup.isFile) append(backup.readText().takeLast(maxChars / 2))
                if (file.isFile) append(file.readText().takeLast(maxChars / 2))
            }.takeLast(maxChars)
        }.getOrDefault("")
    }

    /**
     * Captures numeric process/device memory counters at the exact trim callback.
     * No prompts, transcripts, or user content are recorded.
     */
    fun recordMemoryPressure(context: Context, level: Int) {
        val appContext = context.applicationContext
        record(appContext, "MEMORY", "event=trim level=$level ${readMemorySnapshot(appContext)}")
    }

    fun recordLowMemory(context: Context) {
        val appContext = context.applicationContext
        record(appContext, "MEMORY", "event=low_memory ${readMemorySnapshot(appContext)}")
    }

    private fun readMemorySnapshot(context: Context): String = runCatching {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val pssKb = Debug.getPss()
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
        val totalMb = info.totalMem / (1024L * 1024L)
        val availableMb = info.availMem / (1024L * 1024L)
        val thresholdMb = info.threshold / (1024L * 1024L)
        "total_mb=$totalMb available_mb=$availableMb threshold_mb=$thresholdMb " +
            "low_memory=${info.lowMemory} process_pss_kb=$pssKb native_heap_mb=$nativeHeapMb"
    }.getOrElse { "snapshot=unavailable error_type=${it.javaClass.simpleName.take(60)}" }

    private fun record(context: Context, type: String, message: String, error: Throwable? = null) {
        synchronized(writeLock) {
            runCatching {
                val file = File(context.filesDir, "orion_diagnostics.log")
                if (file.length() > MAX_LOG_BYTES) {
                    val backup = File(context.filesDir, "orion_diagnostics.log.1")
                    backup.delete()
                    if (!file.renameTo(backup)) {
                        file.writeText(file.readText().takeLast((MAX_LOG_BYTES / 2).toInt()))
                    }
                }
                file.appendText(buildString {
                    val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                    val eventId = "E" + eventSequence.incrementAndGet()
                    appendLine("[$timestamp] $type id=$eventId session=$processSessionId: $message")
                    val runtime = Runtime.getRuntime()
                    val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
                    val maxMb = runtime.maxMemory() / (1024L * 1024L)
                    val nativeMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
                    appendLine("memory: javaUsed=${usedMb}MB javaMax=${maxMb}MB nativeHeap=${nativeMb}MB")
                    error?.let { appendLine(formatThrowableWithoutMessages(it)) }
                })
                if (file.length() > MAX_LOG_BYTES) {
                    val tail = file.readText().takeLast((MAX_LOG_BYTES / 2).toInt())
                    file.writeText(tail)
                }
            }
        }
    }

    private val ALLOWED_SEVERITIES = setOf("TRACE", "INFO", "STARTUP", "VOICE", "VOICE_FAILURE", "PROCESS_EXIT", "MEMORY", "WARN", "ERROR", "FATAL")
    private const val MAX_NATIVE_TRACE_LINES = 40
    private const val MAX_THROWABLE_SUMMARY_CHARS = 8_000
    private const val PREFS_NAME = "orion_crash_diagnostics"
    private const val KEY_LAST_EXIT_TIMESTAMP = "last_recorded_exit_timestamp"
    private const val MAX_EXIT_RECORDS = 10
    private const val MAX_TRACE_BYTES = 32 * 1024
    private const val MAX_TRACE_CHARS = 24 * 1024
    private const val MAX_CAUSE_DEPTH = 5
    private const val MAX_FAILURE_FRAMES = 8
    private const val MAX_LOG_BYTES = 512 * 1024L
}
