#!/usr/bin/env bash
# 첨단 AI: only current Gradle sources and official Maven dependencies.
# Default: unsigned review artifact. --signed requires the existing key and
# independently obtained SHA-256 certificate fingerprint. No key generation.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
mode="${1:-}"; output="${2:-}"
[[ "$mode" == --unsigned || "$mode" == --signed ]] && [[ -n "$output" && $# == 2 ]] || {
  echo "Usage: $0 --unsigned|--signed NEW_OUTPUT_DIRECTORY" >&2; exit 2;
}
[[ ! -e "$output" ]] || { echo "Output directory must not exist." >&2; exit 2; }
: "${ANDROID_HOME:?Android SDK must be configured}"
B="$ANDROID_HOME/build-tools/35.0.0"
for tool in aapt2 zipalign apksigner; do test -x "$B/$tool"; done
test -f "$ANDROID_HOME/platforms/android-35/android.jar"
key=""; expected=""
if [[ "$mode" == --signed ]]; then
  : "${CHEOMDAN_AI_KEY:?Existing Cheomdan AI keystore required}"
  : "${CHEOMDAN_AI_KEY_PASSWORD:?Existing key password required}"
  : "${CHEOMDAN_AI_CERT_SHA256:?Trusted previous Cheomdan AI signing certificate fingerprint required}"
  key="$(realpath "$CHEOMDAN_AI_KEY")"
  test -f "$key"
  case "$key" in "$ROOT"/*) echo "Keystore must be outside source tree." >&2; exit 2;; esac
  expected="$(printf '%s' "$CHEOMDAN_AI_CERT_SHA256" | tr -d ':' | tr 'A-F' 'a-f')"
  [[ "$expected" =~ ^[a-f0-9]{64}$ ]] || { echo "Invalid certificate fingerprint." >&2; exit 2; }
fi
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
R8="${CHEOMDAN_R8_JAR:-$WORK/r8.jar}"
if [[ -z "${CHEOMDAN_R8_JAR:-}" ]]; then
  curl --fail --silent --show-error --location --retry 2 --max-time 120 https://storage.googleapis.com/r8-releases/raw/9.1.29/r8.jar -o "$R8"
fi
R8="$(realpath "$R8")"
echo "9a7d1e9e4c2d3ee05482b9695df5f4d8f92c22ebb74603d6be4eab0505467f1a  $R8" | sha256sum -c
V="$(sed -n 's/^versionName=//p' "$ROOT/release.properties")"
C="$(sed -n 's/^versionCode=//p' "$ROOT/release.properties")"
test "$(sed -n 's/^applicationId=//p' "$ROOT/release.properties")" = kr.cheomdan.ai
[[ "$V" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && "$C" =~ ^[0-9]+$ ]]
# Signing credentials are never exposed to the build process.
(
 cd "$ROOT"
 unset CHEOMDAN_AI_KEY CHEOMDAN_AI_KEY_PASSWORD CHEOMDAN_AI_CERT_SHA256
 export CHEOMDAN_R8_JAR="$(realpath "$R8")"
 ./gradlew --no-daemon --console=plain :app:clean :app:assembleRelease
)
APK="$ROOT/app/build/outputs/apk/release/app-release-unsigned.apk"
test -s "$APK"
unzip -tq "$APK"
"$B/aapt2" dump badging "$APK" > "$WORK/badging.txt"
grep -Fq "package: name='kr.cheomdan.ai' versionCode='$C' versionName='$V'" "$WORK/badging.txt"
"$B/zipalign" -c -P 16 4 "$APK"
if [[ "$mode" == --signed ]]; then
  export CHEOMDAN_AI_KEY_PASSWORD
  "$B/apksigner" sign --ks "$key" --ks-key-alias cheomdan-ai --ks-pass env:CHEOMDAN_AI_KEY_PASSWORD --key-pass env:CHEOMDAN_AI_KEY_PASSWORD --out "$WORK/signed.apk" "$APK"
  "$B/apksigner" verify --verbose --print-certs "$WORK/signed.apk" > "$WORK/signature.txt"
  actual="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$WORK/signature.txt")"
  test "$(grep -c '^Signer #[0-9][0-9]* certificate SHA-256 digest:' "$WORK/signature.txt")" = 1
  test "$actual" = "$expected" || { echo "Signing identity does not match prior app; no artifact delivered." >&2; exit 1; }
  "$B/zipalign" -c -P 16 4 "$WORK/signed.apk"
  unzip -tq "$WORK/signed.apk"
  result="cheomdan-ai-$V-signed-review.apk"
  src="$WORK/signed.apk"
else
  result="cheomdan-ai-$V-unsigned.apk"
  src="$APK"
fi
mkdir "$output"
cp "$src" "$output/$result"
cp "$WORK/badging.txt" "$output/"
if [[ "$mode" == --signed ]]; then cp "$WORK/signature.txt" "$output/"; fi
(cd "$output"; sha256sum "$result" > SHA256SUMS; sha256sum -c SHA256SUMS)
echo "No publication or device installation performed; Play Protect verdict not verified."
