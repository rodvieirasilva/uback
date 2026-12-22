# shellcheck shell=bash
# Shared Android Emulator helpers for the UBack shell scripts.
# Usage: source "$REPO_ROOT/scripts/lib/emulator.sh" (after setting REPO_ROOT).

_EMULATOR_LIB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=constants.sh
source "$_EMULATOR_LIB_DIR/constants.sh"

# Prints the first connected emulator serial (empty when none is running).
find_serial() {
  adb devices | awk 'NR>1 && $2=="device" && $1 ~ /^emulator-/ {print $1; exit}'
}

# Starts the test AVD headless. Sets EMU_PID.
#   start_headless <log-file> [detach]
# "detach" keeps it running after the caller exits (setsid nohup, stdin closed).
start_headless() {
  local log_file="$1"
  local mode="${2:-attached}"
  local avd="${UBACK_AVD_NAME:-uback_test_avd}"
  if [[ "$mode" == "detach" ]]; then
    setsid nohup emulator -avd "$avd" -no-window -no-audio -no-boot-anim \
      -gpu swiftshader_indirect -no-snapshot-save \
      >"$log_file" 2>&1 </dev/null &
  else
    emulator -avd "$avd" -no-window -no-audio -no-boot-anim \
      -gpu swiftshader_indirect -no-snapshot-save >"$log_file" 2>&1 &
  fi
  # shellcheck disable=SC2034 # read by the caller (EMU_PID in its cleanup trap)
  EMU_PID=$!
}

# Waits for an emulator serial (2 s per attempt) and prints it, or nothing.
wait_for_serial() {
  local attempts="${1:-90}"
  local serial=""
  for _ in $(seq 1 "$attempts"); do
    serial="$(find_serial)"
    [[ -n "$serial" ]] && break
    sleep 2
  done
  printf '%s' "$serial"
}

# Waits for the device and Android boot to complete, then dismisses the keyguard.
#   wait_for_boot <serial> [attempts]
wait_for_boot() {
  local serial="$1"
  local attempts="${2:-120}"
  adb -s "$serial" wait-for-device
  for _ in $(seq 1 "$attempts"); do
    [[ "$(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]] && break
    sleep 2
  done
  adb -s "$serial" shell input keyevent 82 >/dev/null 2>&1 || true
}

# Backs up the gitignored native defaults asset before a script overwrites it.
# Call restore_defaults_asset from the script's EXIT trap.
#   with_defaults_asset <backup-file>
with_defaults_asset() {
  ASSET="$REPO_ROOT/$DEFAULTS_ASSET_REL"
  ASSET_BACKUP="$1"
  if [[ -f "$ASSET" ]]; then
    cp "$ASSET" "$ASSET_BACKUP"
  fi
}

# Restores (or removes) the defaults asset backed up by with_defaults_asset.
restore_defaults_asset() {
  [[ -n "${ASSET:-}" ]] || return 0
  if [[ -f "${ASSET_BACKUP:-}" ]]; then
    cp "$ASSET_BACKUP" "$ASSET"
  else
    rm -f "$ASSET"
  fi
}

# Grants the app permissions needed for media discovery.
#   grant_media_permissions <serial> <package> [snapshots]
# "snapshots" additionally grants contacts/SMS/call-log reads (E2E device snapshots).
grant_media_permissions() {
  local serial="$1"
  local pkg="$2"
  local with_snapshots="${3:-}"
  adb -s "$serial" shell pm grant "$pkg" android.permission.READ_MEDIA_IMAGES >/dev/null 2>&1 || true
  adb -s "$serial" shell pm grant "$pkg" android.permission.READ_MEDIA_VIDEO >/dev/null 2>&1 || true
  adb -s "$serial" shell pm grant "$pkg" android.permission.READ_MEDIA_AUDIO >/dev/null 2>&1 || true
  adb -s "$serial" shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
  if [[ "$with_snapshots" == "snapshots" ]]; then
    adb -s "$serial" shell pm grant "$pkg" android.permission.READ_CONTACTS >/dev/null 2>&1 || true
    adb -s "$serial" shell pm grant "$pkg" android.permission.READ_SMS >/dev/null 2>&1 || true
    adb -s "$serial" shell pm grant "$pkg" android.permission.READ_CALL_LOG >/dev/null 2>&1 || true
  fi
  adb -s "$serial" shell appops set "$pkg" MANAGE_EXTERNAL_STORAGE allow >/dev/null 2>&1 || true
}
