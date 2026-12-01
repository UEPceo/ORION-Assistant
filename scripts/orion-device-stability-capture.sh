#!/usr/bin/env bash
set -Eeuo pipefail

PACKAGE="${ORION_PACKAGE:-com.aistudio.orionvoicelab.kxrqmw}"
DURATION_MINUTES="${1:-20}"
if ! [[ "$DURATION_MINUTES" =~ ^[0-9]+$ ]] || (( DURATION_MINUTES < 1 || DURATION_MINUTES > 60 )); then
  echo "Usage: $0 [duration_minutes: 1..60]" >&2
  exit 2
fi
command -v adb >/dev/null || { echo "adb is required (Android platform-tools)." >&2; exit 2; }
DEVICE_COUNT="$(adb devices | awk 'NR>1 && $2=="device" {n++} END {print n+0}')"
if (( DEVICE_COUNT != 1 )); then
  echo "Connect exactly one authorized Android device. Found: $DEVICE_COUNT" >&2
  adb devices -l
  exit 2
fi

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT="${PWD}/orion-device-validation-${STAMP}"
mkdir -p "$OUT"
{
  echo "UTC start: $STAMP"
  echo "Package: $PACKAGE"
  echo "Duration requested: ${DURATION_MINUTES}m"
  adb shell getprop ro.product.manufacturer
  adb shell getprop ro.product.model
  adb shell getprop ro.build.version.release
  adb shell getprop ro.build.version.sdk
  adb shell getprop ro.build.fingerprint
} > "$OUT/device.txt"
adb shell dumpsys meminfo "$PACKAGE" > "$OUT/meminfo-before.txt" 2>&1 || true
adb shell dumpsys activity processes > "$OUT/processes-before.txt" 2>&1 || true

echo "Capturing device logcat and periodic memory snapshots to: $OUT"
echo "Use ORION on the phone now. Do not share these raw logs without reviewing/redacting them."
adb logcat -v threadtime > "$OUT/logcat.txt" 2>&1 &
LOGCAT_PID=$!
cleanup() {
  kill "$LOGCAT_PID" 2>/dev/null || true
  wait "$LOGCAT_PID" 2>/dev/null || true
  adb shell dumpsys meminfo "$PACKAGE" > "$OUT/meminfo-after.txt" 2>&1 || true
  adb shell dumpsys activity processes > "$OUT/processes-after.txt" 2>&1 || true
  adb logcat -d -v threadtime -s AndroidRuntime libc ActivityManager ActivityTaskManager > "$OUT/crash-snapshot.txt" 2>&1 || true
  echo "Capture complete: $OUT"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

for ((i=0; i<DURATION_MINUTES*2; i++)); do
  printf '\n[%s] sample %d\n' "$(date -u +%FT%TZ)" "$i" >> "$OUT/memory-samples.txt"
  adb shell dumpsys meminfo "$PACKAGE" >> "$OUT/memory-samples.txt" 2>&1 || echo "App process not present." >> "$OUT/memory-samples.txt"
  sleep 30
done
