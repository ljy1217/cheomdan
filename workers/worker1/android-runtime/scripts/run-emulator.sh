#!/usr/bin/env bash
set -euo pipefail

PACKAGE="org.att23.worker1.runtime"
ACTIVITY="$PACKAGE/.BenchmarkActivity"
AVD_NAME="att24_x86_64"
SYSTEM_IMAGE="system-images;android-35;google_apis;x86_64"
ANDROID_HOME="${ANDROID_HOME:?ANDROID_HOME is required}"
RUNNER_TEMP="${RUNNER_TEMP:-/tmp}"
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
SDKMANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
AVDMANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
ADB="$ANDROID_HOME/platform-tools/adb"

yes | "$SDKMANAGER" --licenses >/dev/null || true
"$SDKMANAGER" --install \
  "platform-tools" "platforms;android-35" "build-tools;35.0.0" \
  "emulator" "$SYSTEM_IMAGE"
printf 'no\n' | "$AVDMANAGER" create avd --force --name "$AVD_NAME" --package "$SYSTEM_IMAGE" --device pixel_2
"$ANDROID_HOME/emulator/emulator" -avd "$AVD_NAME" -no-window -no-audio \
  -no-boot-anim -no-snapshot-save -gpu swiftshader_indirect >"$RUNNER_TEMP/att24-emulator.log" 2>&1 &
EMU_PID=$!
cleanup() {
  kill "$EMU_PID" 2>/dev/null || true
  wait "$EMU_PID" 2>/dev/null || true
}
trap cleanup EXIT

"$ADB" wait-for-device
booted=0
for _ in $(seq 1 90); do
  if [[ "$("$ADB" shell getprop sys.boot_completed | tr -d '\r')" == "1" ]]; then
    booted=1
    break
  fi
  sleep 4
done
test "$booted" = 1
"$ADB" shell input keyevent 82 >/dev/null || true
"$ADB" logcat -c
"$ADB" install -r "$1"
"$ADB" shell am start -W -n "$ACTIVITY" --ez autorun true

status=0
for _ in $(seq 1 120); do
  LOG="$RUNNER_TEMP/att24-logcat.txt"
  "$ADB" logcat -d -s Att24Bench:I Att24Bench:E >"$LOG"
  if grep -Fq "ATT24_SUITE=PASS" "$LOG"; then status=1; break; fi
  if grep -Fq "ATT24_SUITE=FAIL" "$LOG"; then cat "$LOG"; exit 1; fi
  sleep 2
done
if [[ "$status" != 1 ]]; then
  cat "$RUNNER_TEMP/att24-emulator.log" || true
  cat "$RUNNER_TEMP/att24-logcat.txt" || true
  echo "Android emulator suite did not report completion" >&2
  exit 1
fi

"$ADB" exec-out run-as "$PACKAGE" cat files/att24-raw.csv >"$RUNNER_TEMP/att24-raw.csv"
"$ADB" exec-out run-as "$PACKAGE" cat files/att24-summary.csv >"$RUNNER_TEMP/att24-summary.csv"
cp "$RUNNER_TEMP/att24-logcat.txt" "$RUNNER_TEMP/att24-logcat-captured.txt"
cat "$RUNNER_TEMP/att24-logcat.txt"
head -n 20 "$RUNNER_TEMP/att24-raw.csv"
cat "$RUNNER_TEMP/att24-summary.csv"
sha256sum "$1" "$RUNNER_TEMP/att24-raw.csv" "$RUNNER_TEMP/att24-summary.csv"
