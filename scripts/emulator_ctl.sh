#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=lib/emulator.sh
source "$REPO_ROOT/scripts/lib/emulator.sh"
AVD_NAME="${UBACK_AVD_NAME:-uback_test_avd}"
LOG_FILE="${UBACK_EMULATOR_LOG:-/tmp/uback-emulator.log}"
CMD="${1:-status}"

case "$CMD" in
  start)
    bash "$REPO_ROOT/scripts/ensure_avd.sh"
    EXISTING="$(find_serial)"
    if [[ -n "$EXISTING" ]]; then
      echo "Emulator already running: $EXISTING"
      exit 0
    fi
    echo "Starting persistent headless emulator ($AVD_NAME)..."
    start_headless "$LOG_FILE" detach
    EMU="$(wait_for_serial 90)"
    if [[ -z "$EMU" ]]; then
      echo "ERROR: Emulator failed to start. See $LOG_FILE" >&2
      exit 1
    fi
    wait_for_boot "$EMU" 90
    echo "Emulator ready: $EMU (will stay running until 'mise run emulator-stop')"
    ;;
  stop)
    EMU="$(find_serial)"
    if [[ -z "$EMU" ]]; then
      echo "No running emulator found."
      exit 0
    fi
    adb -s "$EMU" emu kill
    echo "Stopped emulator: $EMU"
    ;;
  status)
    EMU="$(find_serial)"
    if [[ -n "$EMU" ]]; then
      echo "Running: $EMU"
    else
      echo "Not running"
    fi
    ;;
  *)
    echo "Usage: $0 {start|stop|status}" >&2
    exit 2
    ;;
esac
