# ORION Error Traceability

## Purpose
Local-first technical trace for recoverable errors, exceptions, fatal crashes, Android process exits, memory pressure, startup stages, ASR lifecycle, and report-export failures.

## Event records
- Every log write receives an incremental event ID and a process-session ID. The session ID changes on each app process start.
- recordEvent accepts severity, category, event, component, message, throwable, and optional trace/correlation ID.
- recordBreadcrumb captures lifecycle and operation stages without storing user conversation content.
- recordOperationalError remains compatible with existing call sites and routes failures through the shared logger.
- Uncaught Java/Kotlin exceptions and Android historical process-exit reports are preserved. Non-fatal runtime Errors, including native linkage failures, are captured at the conversation-turn boundary; VM-fatal errors are rethrown to the process handler.
- Voice metrics are allowlisted; transcript text and audio are not logged by voice-event metrics.
- Conversation traces distinguish microphone capture start/stop/failure, ASR start/completion/failure, context resolution, model generation, streamed-text fallback, empty output, answer verification, assistant persistence, TTS enqueue/synthesis, PCM delivery, playback start/stop, and degraded-versus-successful TTS completion.
- Timing metadata records elapsed context/generation/verification time and first-token latency. Failure labels are restricted to exception class identifiers; free-form exception messages and transcripts are not included in voice-stage events.
- Conversation-stage diagnostics distinguish LLM completion, cancellation, empty output, assistant-text readiness, and voice barge-in. Cancellation context is limited to boolean session/generation validity flags.
- Voice barge-in is accepted only while ORION is actively speaking; microphone/VAD activity during LLM processing is discarded so it cannot cancel an in-flight answer.
- Diagnostic storage rotates at 512 KiB to one previous file. Export combines the rotated and active tail with a 64 KiB cap.
- Export errors themselves are persisted to the trace.

## Severity guidance
TRACE = breadcrumb; INFO = normal lifecycle; WARN = recoverable or degraded behavior; ERROR = operation failed; FATAL = process crash/exit evidence.

## Privacy and limitations
The log remains in app-private storage and is only exported through the user's explicit diagnostic export. Exception messages and stack traces can still include implementation details or sensitive text from third-party exceptions; review the report before sharing. Trace IDs correlate events but are not a guarantee of causal attribution. Android ANR/native process-exit evidence depends on OS availability.

## Manual validation
1. Trigger a harmless recoverable error and confirm its event/session IDs appear in both recent errors and exported report.
2. Run an ASR session and verify lifecycle breadcrumbs; confirm transcripts are absent from trace.
3. Exercise an LLM turn and verify context/generation/verification stages, first-token timing, and empty-output versus streamed-fallback classification.
4. Force a capture/ASR failure and a TTS synthesis/playback failure; verify the report identifies the failing boundary without recording transcript, exception message, or spoken text.
5. While ORION is processing an LLM turn, speak briefly and confirm the generation continues; while ORION is speaking, sustained speech should still interrupt playback.
6. Export diagnostics twice, including after a simulated export failure, and verify export failure itself is logged.
7. Generate enough log volume to rotate; verify both files are included, bounded, and readable.
8. Force-stop/reopen after a crash or process exit and verify historical exit information is captured where Android supports it.
