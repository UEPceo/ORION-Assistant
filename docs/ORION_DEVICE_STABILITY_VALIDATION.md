# ORION physical voice stability validation

This protocol closes a gap that unit tests and APK builds cannot prove: real Android audio devices, native model runtimes, process memory pressure, lifecycle transitions, and repeated turn handling.

## Capture setup

1. Install the latest debug APK built from the exact tested commit; record the APK SHA-256 and commit.
2. Connect one authorized Android device with USB debugging enabled. Use a reference device and record model, Android version, available RAM, and battery/thermal state.
3. From the repository root, run `bash scripts/orion-device-stability-capture.sh 20`. The script records device metadata, logcat, process/memory snapshots and a crash-focused log excerpt in a timestamped local directory.
4. Keep the capture private. Full logcat may contain notifications, user text, identifiers, or other sensitive material. Review and redact before sharing.
5. The script does **not** automate voice actions or claim to validate them; perform the checklist manually during the capture.

## Test sequence (record pass/fail and observations)

| # | Test | Expected result |
|---|---|---|
| 1 | Launch ORION, allow startup/download completion, initiate a voice call | Models finish loading; mic and call state become ready; no crash |
| 2 | Ask a short question and wait for complete spoken + text response | Transcript and audio complete; no clipped final PCM |
| 3 | Ask a second question immediately after turn 1 | A new turn completes without restart or stale session state |
| 4 | Complete turns 3–5 with varied short requests | Five consecutive completed turns; no growing delay, stuck state or duplicate playback |
| 5 | Complete turns 6–10, including one longer answer | Ten consecutive turns; note latency and audible integrity |
| 6 | Interrupt TTS by speaking (barge-in) | Playback stops promptly; the new utterance is captured and answered |
| 7 | Toggle mute, speak while muted, unmute, speak again | Muted audio is not transcribed; normal capture resumes after unmute |
| 8 | Put app in background briefly, return to foreground | UI recovers; call/model states are coherent; no unintended playback/capture |
| 9 | End call, start another call, complete one turn | Clean restart; no dead audio route or duplicate engine/session |
| 10 | Repeat end/start rapidly twice, then complete a turn | No crash, stale callbacks, deadlock or native runtime corruption |
| 11 | (Optional stress) Run a memory-heavy foreground app, then return to ORION | ORION degrades/reclaims only when safe; no process death or unsafe active-turn release |
| 12 | Export ORION diagnostics after tests | Export succeeds; compare timings, model states and errors with capture |

## Evidence to save

- Commit SHA and APK SHA-256.
- Device/Android details, available RAM, test date, and test table with each PASS/FAIL.
- ORION's exported diagnostic report (review and redact first).
- Capture directory: `logcat.txt`, `crash-snapshot.txt`, `memory-samples.txt`, before/after `meminfo`, and process snapshots.
- Any observed failure: exact test number, approximate time, what was heard/seen, whether the process restarted, and the last diagnostic event. Avoid sharing raw transcripts or unrelated logcat lines.

## Stop conditions

Stop testing and mark the run failed if ORION crashes, loses its active session, produces repeated truncated/garbled audio, remains stuck beyond 60 seconds, or attempts an action without the expected confirmation. Do not keep restarting in a way that overwrites evidence.

## Status

CI coverage is necessary but not a substitute for this checklist. A phase is only physically validated when all required tests (1–10) pass on the reference device and the exported diagnostics show no unexplained fatal/native crash or sustained memory failure. Test 11 is optional stress coverage.
