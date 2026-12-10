#!/usr/bin/env bash
set -uo pipefail

PACKAGE="org.att23.worker1.runtime"
ACTIVITY="$PACKAGE/.BenchmarkActivity"
AVD_NAME="att211_x86_64"
SYSTEM_IMAGE="system-images;android-35;google_apis;x86_64"
ANDROID_HOME="${ANDROID_HOME:?ANDROID_HOME is required}"
RUNNER_TEMP="${RUNNER_TEMP:-/tmp}"
EVIDENCE_DIR="${2:-$RUNNER_TEMP/att211-evidence}"
mkdir -p "$EVIDENCE_DIR" || exit 2
export ANDROID_SDK_HOME="${ANDROID_SDK_HOME:-$HOME}"
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$ANDROID_SDK_HOME/.android/avd}"
mkdir -p "$ANDROID_AVD_HOME" || exit 2
{
  echo "ANDROID_SDK_HOME=$ANDROID_SDK_HOME"
  echo "ANDROID_AVD_HOME=$ANDROID_AVD_HOME"
  echo "AVD_PATH=$ANDROID_AVD_HOME/$AVD_NAME.avd"
} > "$EVIDENCE_DIR/avd-paths.txt"
AVDMANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
ADB="$ANDROID_HOME/platform-tools/adb"
EMULATOR="$ANDROID_HOME/emulator/emulator"
EMU_PID=""

record_status() {
  printf '%s\n' "$2" >"$EVIDENCE_DIR/$1.exit"
}
run_bounded() {
  local label="$1" seconds="$2"
  shift 2
  timeout --signal=TERM --kill-after=5s "${seconds}s" "$@" \
    >"$EVIDENCE_DIR/$label.stdout.log" 2>"$EVIDENCE_DIR/$label.stderr.log"
  local rc=$?
  record_status "$label" "$rc"
  return "$rc"
}
collect_diagnostics() {
  if [[ -x "$ADB" ]]; then
    run_bounded adb-devices 30 "$ADB" devices -l
    run_bounded adb-logcat 30 "$ADB" logcat -d -v threadtime
  else
    echo "adb executable unavailable: $ADB" >"$EVIDENCE_DIR/adb-unavailable.log"
    record_status adb-devices 127
    record_status adb-logcat 127
  fi
  if [[ -f "$RUNNER_TEMP/att211-emulator.log" ]]; then
    cp "$RUNNER_TEMP/att211-emulator.log" "$EVIDENCE_DIR/emulator.log"
  fi
}
finish() {
  local rc=$?
  trap - EXIT
  collect_diagnostics
  if [[ -n "$EMU_PID" ]]; then
    kill "$EMU_PID" 2>"$EVIDENCE_DIR/emulator-kill.stderr.log"
    echo "$?" >"$EVIDENCE_DIR/emulator-kill.exit"
    for _ in $(seq 1 10); do
      if ! kill -0 "$EMU_PID" 2>/dev/null; then
        break
      fi
      sleep 1
    done
    if kill -0 "$EMU_PID" 2>/dev/null; then
      kill -KILL "$EMU_PID" 2>"$EVIDENCE_DIR/emulator-kill-force.stderr.log"
      echo "$?" >"$EVIDENCE_DIR/emulator-kill-force.exit"
    fi
    wait "$EMU_PID" 2>"$EVIDENCE_DIR/emulator-wait.stderr.log"
    echo "$?" >"$EVIDENCE_DIR/emulator-wait.exit"
  fi
  printf '%s\n' "$rc" >"$EVIDENCE_DIR/script-exit-status.txt"
  exit "$rc"
}
trap finish EXIT

if [[ ! -s "${1:?APK path is required}" ]]; then
  echo "APK missing or empty: ${1:-unset}" >&2
  exit 2
fi

if ! run_bounded avd-create 90 "$AVDMANAGER" create avd --force \
    --name "$AVD_NAME" --package "$SYSTEM_IMAGE" --device pixel_2 \
    --path "$ANDROID_AVD_HOME/$AVD_NAME.avd"; then
  echo "avdmanager create timed out or failed" >&2
  exit 1
fi
if [[ ! -s "$ANDROID_AVD_HOME/$AVD_NAME.ini" ||
      ! -s "$ANDROID_AVD_HOME/$AVD_NAME.avd/config.ini" ]]; then
  run_bounded avd-list 30 "$AVDMANAGER" list avd
  {
    echo "AVD files missing from configured home: $ANDROID_AVD_HOME"
    ls -la "$ANDROID_AVD_HOME"
  } > "$EVIDENCE_DIR/avd-files-missing.log" 2>&1
  echo "AVD manager did not create the expected .ini and config.ini" >&2
  exit 1
fi

"$EMULATOR" -avd "$AVD_NAME" -no-window -no-audio -no-boot-anim \
  -no-snapshot-save -gpu swiftshader_indirect >"$RUNNER_TEMP/att211-emulator.log" 2>&1 &
EMU_PID=$!
printf '%s\n' "$EMU_PID" >"$EVIDENCE_DIR/emulator.pid"

if ! run_bounded adb-wait-for-device 90 "$ADB" wait-for-device; then
  echo "adb wait-for-device timed out or failed" >&2
  exit 1
fi

timeout --signal=TERM --kill-after=5s 240s bash -c '
  set -u
  adb_path="$1"
  while :; do
    output=$(timeout --signal=TERM --kill-after=2s 10s "$adb_path" shell getprop sys.boot_completed 2>&1)
    rc=$?
    printf "poll_rc=%s sys.boot_completed=%s\n" "$rc" "$output"
    if [[ "$rc" -eq 0 && "$(printf "%s" "$output" | tr -d "\r")" == "1" ]]; then
      exit 0
    fi
    sleep 2
  done
' _ "$ADB" >"$EVIDENCE_DIR/boot-poll.log" 2>&1
boot_rc=$?
record_status boot-poll "$boot_rc"
if [[ "$boot_rc" -ne 0 ]]; then
  echo "Android boot property polling timed out or failed" >&2
  exit 1
fi

if ! run_bounded adb-logcat-clear 30 "$ADB" logcat -c; then
  echo "adb logcat clear timed out or failed" >&2
  exit 1
fi
if ! run_bounded apk-install 180 "$ADB" install -r "$1"; then
  echo "APK install timed out or failed" >&2
  exit 1
fi
if ! run_bounded activity-start 90 "$ADB" shell am start -W -n "$ACTIVITY" --ez autorun true; then
  echo "Activity launch timed out or failed" >&2
  exit 1
fi

suite_rc=0
timeout --signal=TERM --kill-after=5s 300s bash -c '
  set -u
  adb_path="$1"
  output="$2"
  while :; do
    timeout --signal=TERM --kill-after=2s 15s "$adb_path" logcat -d -s Att211Bench:I Att211Bench:E >>"$output" 2>&1
    rc=$?
    printf "logcat_poll_rc=%s\n" "$rc" >>"$output"
    if [[ "$rc" -ne 0 ]]; then exit "$rc"; fi
    if grep -Fq "ATT211_SUITE=PASS" "$output"; then exit 0; fi
    if grep -Fq "ATT211_SUITE=FAIL" "$output"; then exit 1; fi
    sleep 2
  done
' _ "$ADB" "$EVIDENCE_DIR/suite-logcat.log"
suite_rc=$?
record_status suite-wait "$suite_rc"
if [[ "$suite_rc" -ne 0 ]]; then
  echo "Android suite failed or timed out; inspect suite-logcat.log" >&2
  exit 1
fi

if ! run_bounded result-raw-csv 30 "$ADB" exec-out run-as "$PACKAGE" cat files/att211-raw.csv; then
  echo "Could not export raw CSV" >&2
  exit 1
fi
if ! run_bounded result-summary-csv 30 "$ADB" exec-out run-as "$PACKAGE" cat files/att211-summary.csv; then
  echo "Could not export summary CSV" >&2
  exit 1
fi
if ! cp "$EVIDENCE_DIR/result-raw-csv.stdout.log" "$EVIDENCE_DIR/att211-raw.csv"; then
  echo "Could not stage raw CSV" >&2
  exit 1
fi
if ! cp "$EVIDENCE_DIR/result-summary-csv.stdout.log" "$EVIDENCE_DIR/att211-summary.csv"; then
  echo "Could not stage summary CSV" >&2
  exit 1
fi
if ! sha256sum "$1" "$EVIDENCE_DIR/att211-raw.csv" "$EVIDENCE_DIR/att211-summary.csv" \
    >"$EVIDENCE_DIR/SHA256SUMS"; then
  echo "Could not hash APK and result CSVs" >&2
  exit 1
fi
echo "ATT211_EMULATOR_SUITE_PASS"
