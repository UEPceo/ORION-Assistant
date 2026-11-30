# ORION Error Traceability

## Purpose
Local-first technical trace for recoverable errors, exceptions, fatal crashes, Android process exits, memory pressure, startup stages, ASR lifecycle, and report-export failures.

## Event records
- Every log write receives an incremental event ID and a process-session ID. The session ID changes on each app process start.
- recordEvent accepts severity, category, event, component, message, throwable, and optional trace/correlation ID. Free-form message values are retained in the API for source compatibility but are never written to disk.
- recordBreadcrumb stores only sanitized identifier labels; its message argument is ignored.
- recordOperationalError stores sanitized event/component identifiers and a safe exception summary; its message argument is ignored.
- Exception summaries retain exception class names and bounded stack-frame locations, never exception messages or arbitrary cause text.
- Android process-exit descriptions are omitted. OS traces are reduced to stack-frame-shaped lines before storage.
- Uncaught Java/Kotlin exceptions and Android historical process-exit reports are preserved.
- Voice metrics are allowlisted; transcript text and audio are not logged by voice-event metrics.
- Diagnostic storage rotates at 512 KiB to one previous file. Export combines the rotated and active tail with a 64 KiB cap.
- Export errors themselves are persisted to the trace.

## Severity guidance
TRACE = breadcrumb; INFO = normal lifecycle; WARN = recoverable or degraded behavior; ERROR = operation failed; FATAL = process crash/exit evidence.

## Privacy and limitations
The log remains in app-private storage and is only exported through the user's explicit diagnostic export. Free-form messages, exception messages and arbitrary OS process-exit descriptions are excluded. Stack-frame class/method names and file locations remain because they are required to locate defects; review reports before sharing because these can reveal implementation details. Trace IDs correlate events but are not a guarantee of causal attribution. Android ANR/native process-exit evidence depends on OS availability.

## Manual validation
1. Trigger a harmless recoverable error and confirm its event/session IDs appear in both recent errors and exported report.
2. Run an ASR session and verify lifecycle breadcrumbs; confirm transcripts are absent from trace.
3. Export diagnostics twice, including after a simulated export failure, and verify export failure itself is logged.
4. Generate enough log volume to rotate; verify both files are included, bounded, and readable.
5. Force-stop/reopen after a crash or process exit and verify historical exit information is captured where Android supports it.
