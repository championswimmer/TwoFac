#!/usr/bin/env bash
set -euo pipefail

APP_ID="tech.arnav.twofac.app"
ACTIVITY="$APP_ID/tech.arnav.twofac.watch.presentation.MainActivity"
OUTPUT_DIR="${OUTPUT_DIR:-docs/screenshots}"
CAPTURE_WAIT_SECONDS="${CAPTURE_WAIT_SECONDS:-5}"
CAPTURE_SWIPE_WAIT_SECONDS="${CAPTURE_SWIPE_WAIT_SECONDS:-3}"

if ! command -v adb >/dev/null 2>&1; then
  echo "adb is required on PATH" >&2
  exit 1
fi

if [[ -z "${ANDROID_SERIAL:-}" ]]; then
  mapfile -t devices < <(adb devices | awk '$2 == "device" && $1 ~ /^emulator-/ { print $1 }')
  if [[ ${#devices[@]} -ne 1 ]]; then
    echo "Set ANDROID_SERIAL to the target Wear OS emulator" >&2
    exit 1
  fi
  ANDROID_SERIAL="${devices[0]}"
fi

adb() {
  command adb -s "$ANDROID_SERIAL" "$@"
}

capture() {
  local filename="$1"
  mkdir -p "$OUTPUT_DIR"
  adb exec-out screencap -p > "$OUTPUT_DIR/$filename"
  echo "Captured $OUTPUT_DIR/$filename"
}

launch() {
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell am start -n "$ACTIVITY" >/dev/null
  sleep "$CAPTURE_WAIT_SECONDS"
}

if [[ "${SKIP_BUILD:-0}" != 1 ]]; then
  ANDROID_SERIAL="$ANDROID_SERIAL" ./gradlew :watchApp:installDebug
fi

adb shell pm clear "$APP_ID" >/dev/null
launch
capture "wearos-01-empty-state.png"

generated_at="$(date +%s)"
snapshot="$(cat <<JSON
{"snapshot":{"version":1,"generatedAtEpochSec":$generated_at,"accounts":[{"accountId":"screenshot-github","issuer":"GitHub","issuerIconKey":"github","accountLabel":"dev@example.com","otpAuthUri":"otpauth://totp/GitHub:dev@example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub","color":"blue"},{"accountId":"screenshot-google","issuer":"Google","issuerIconKey":"google","accountLabel":"twofac.demo@gmail.com","otpAuthUri":"otpauth://totp/Google:twofac.demo@gmail.com?secret=GEZDGNBVGY3TQOJQ&issuer=Google","color":"green"},{"accountId":"screenshot-microsoft","issuer":"Microsoft","issuerIconKey":"microsoft","accountLabel":"demo@outlook.com","otpAuthUri":"otpauth://totp/Microsoft:demo@outlook.com?secret=KRUGS4ZANFZSAYJA&issuer=Microsoft","color":"purple"}]},"lastSyncedAtEpochSec":$generated_at,"lastError":null}
JSON
)"
encoded_snapshot="$(printf '%s' "$snapshot" | base64 | tr -d '\n')"

adb shell am force-stop "$APP_ID"
adb shell run-as "$APP_ID" mkdir -p files
adb shell "run-as '$APP_ID' sh -c \"echo '$encoded_snapshot' | base64 -d > files/watch_sync_snapshot.json\""
launch
capture "wearos-02-github-account.png"

adb shell input touchscreen swipe 227 360 227 100 1000
sleep "$CAPTURE_SWIPE_WAIT_SECONDS"
capture "wearos-03-google-account.png"

adb shell input touchscreen swipe 227 360 227 100 1000
sleep "$CAPTURE_SWIPE_WAIT_SECONDS"
capture "wearos-04-microsoft-account.png"
