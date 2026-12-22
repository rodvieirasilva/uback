#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=lib/constants.sh
source "$REPO_ROOT/scripts/lib/constants.sh"
# shellcheck source=lib/emulator.sh
source "$REPO_ROOT/scripts/lib/emulator.sh"
AVD_NAME="${UBACK_AVD_NAME:-uback_test_avd}"
PKG="$APP_ID"
OUT_DIR="$REPO_ROOT/docs/screenshots"
APK_PATH="$REPO_ROOT/android/build/outputs/apk/debug/app-debug.apk"

STARTED_EMULATOR=0
EMU_PID=""
EMU_SERIAL=""
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/uback-shots-XXXXXX")"

cleanup() {
  restore_defaults_asset
  if [[ "$STARTED_EMULATOR" -eq 1 && "${KEEP_EMULATOR:-0}" != "1" ]]; then
    [[ -n "$EMU_SERIAL" ]] && adb -s "$EMU_SERIAL" emu kill >/dev/null 2>&1 || true
    [[ -n "$EMU_PID" ]] && kill -0 "$EMU_PID" 2>/dev/null && kill "$EMU_PID" 2>/dev/null || true
  fi
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

# Clean demo defaults for the screenshots: never the real config.
with_defaults_asset "$TMP_DIR/uback-defaults.json.bak"
cp "$REPO_ROOT/scripts/e2e/fixtures/screenshot-demo.toml" "$TMP_DIR/demo-config.toml"
python3 "$REPO_ROOT/scripts/parse_config.py" --config "$TMP_DIR/demo-config.toml" >/dev/null

# Build APK BEFORE starting emulator so Gradle CPU load doesn't trigger System UI ANR.
if [[ "${SKIP_BUILD:-0}" != "1" || ! -f "$APK_PATH" ]]; then
  echo "==> Building screenshot APK with clean demo SMB defaults..."
  cd "$REPO_ROOT/android"
  ./gradlew assembleDebug
fi

EMU_SERIAL="$(find_serial)"
if [[ -z "$EMU_SERIAL" ]]; then
  bash "$REPO_ROOT/scripts/ensure_avd.sh"
  echo "==> Starting headless Android Emulator ($AVD_NAME) for screenshots..."
  start_headless "$TMP_DIR/emulator.log"
  STARTED_EMULATOR=1
  EMU_SERIAL="$(wait_for_serial 90)"
fi

wait_for_boot "$EMU_SERIAL" 120
sleep 3

adb -s "$EMU_SERIAL" install -r "$APK_PATH"
adb -s "$EMU_SERIAL" shell pm clear "$PKG" >/dev/null 2>&1 || true
grant_media_permissions "$EMU_SERIAL" "$PKG"

python3 "$REPO_ROOT/scripts/capture_screenshots.py" "$EMU_SERIAL" "$OUT_DIR"
echo "==> Screenshots updated in $OUT_DIR"
