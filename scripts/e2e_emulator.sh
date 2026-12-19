#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
AVD_NAME="${UBACK_AVD_NAME:-uback_test_avd}"
SMB_PORT="${UBACK_E2E_SMB_PORT:-4455}"
CHAOS_MODE="${UBACK_E2E_CHAOS:-0}"
BACKEND_SMB_PORT="$SMB_PORT"
if [[ "$CHAOS_MODE" == "1" ]]; then
  BACKEND_SMB_PORT="$((SMB_PORT + 1))"
fi
SMB_USER="testuser"
SMB_PASS="testpass"
SMB_SHARE="safe"
SMB_BASE_PATH="local/phone"
PKG="uback.rodvieirasilva.github.io"

STARTED_EMULATOR=0
EMU_PID=""
SMB_PID=""
PROXY_PID=""
EMU_SERIAL=""
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/uback-e2e-XXXXXX")"
SMB_ROOT="$TMP_DIR/smb_share"
SEED_DIR="$TMP_DIR/seed"
S3_ROOT="$TMP_DIR/s3_root"
S3_PID=""
mkdir -p "$SMB_ROOT/$SMB_BASE_PATH" "$SEED_DIR" "$S3_ROOT"

cleanup() {
  local exit_code=$?
  if [[ "$exit_code" -ne 0 ]]; then
    echo "==> E2E failed (exit $exit_code). Diagnostics:" >&2
    if [[ -n "$EMU_SERIAL" ]]; then
      echo "--- logcat (UBack) ---" >&2
      adb -s "$EMU_SERIAL" logcat -d -s UBack:V AndroidRuntime:E 2>/dev/null | tail -n 60 >&2 || true
    fi
    if [[ -f "$TMP_DIR/smbserver.log" ]]; then
      echo "--- smbserver.log ---" >&2
      tail -n 40 "$TMP_DIR/smbserver.log" >&2 || true
    fi
  fi
  echo "==> Cleaning up E2E resources..."
  if [[ -n "$PROXY_PID" ]] && kill -0 "$PROXY_PID" 2>/dev/null; then
    kill "$PROXY_PID" 2>/dev/null || true
    wait "$PROXY_PID" 2>/dev/null || true
  fi
  if [[ -n "$SMB_PID" ]] && kill -0 "$SMB_PID" 2>/dev/null; then
    kill "$SMB_PID" 2>/dev/null || true
    wait "$SMB_PID" 2>/dev/null || true
  fi
  if [[ -n "$S3_PID" ]] && kill -0 "$S3_PID" 2>/dev/null; then
    kill "$S3_PID" 2>/dev/null || true
    wait "$S3_PID" 2>/dev/null || true
  fi
  if [[ "$STARTED_EMULATOR" -eq 1 && "${KEEP_EMULATOR:-0}" != "1" ]]; then
    if [[ -n "$EMU_SERIAL" ]]; then
      adb -s "$EMU_SERIAL" emu kill >/dev/null 2>&1 || true
    fi
    if [[ -n "$EMU_PID" ]] && kill -0 "$EMU_PID" 2>/dev/null; then
      kill "$EMU_PID" 2>/dev/null || true
    fi
  fi
  rm -rf "$TMP_DIR"
  exit "$exit_code"
}
trap cleanup EXIT

ensure_emulator() {
  EMU_SERIAL="$(adb devices | awk 'NR>1 && $2=="device" && $1 ~ /^emulator-/ {print $1; exit}')"
  if [[ -z "$EMU_SERIAL" ]]; then
    bash "$REPO_ROOT/scripts/ensure_avd.sh"
    echo "==> Starting headless Android Emulator ($AVD_NAME)..."
    emulator -avd "$AVD_NAME" -no-window -no-audio -no-boot-anim \
      -gpu swiftshader_indirect -no-snapshot-save >"$TMP_DIR/emulator.log" 2>&1 &
    EMU_PID=$!
    STARTED_EMULATOR=1

    for _ in $(seq 1 90); do
      EMU_SERIAL="$(adb devices | awk 'NR>1 && $2=="device" && $1 ~ /^emulator-/ {print $1; exit}')"
      [[ -n "$EMU_SERIAL" ]] && break
      sleep 2
    done
    if [[ -z "$EMU_SERIAL" ]]; then
      echo "ERROR: Emulator did not come online:" >&2
      tail -n 40 "$TMP_DIR/emulator.log" >&2
      exit 1
    fi
  fi

  adb -s "$EMU_SERIAL" wait-for-device
  for _ in $(seq 1 120); do
    [[ "$(adb -s "$EMU_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]] && break
    sleep 2
  done
  adb -s "$EMU_SERIAL" shell input keyevent 82 >/dev/null 2>&1 || true

  # Wait until Android FUSE /storage/emulated/0 storage is fully mounted and writable
  for _ in $(seq 1 60); do
    if adb -s "$EMU_SERIAL" shell "mkdir -p /sdcard/DCIM/Camera && touch /sdcard/DCIM/Camera/.uback_ready && rm -f /sdcard/DCIM/Camera/.uback_ready" >/dev/null 2>&1; then
      break
    fi
    sleep 2
  done
  echo "==> Emulator $EMU_SERIAL ready."
}

start_smb_server() {
  echo "==> Starting local S3-compatible server on 0.0.0.0:9009..."
  PYTHONUNBUFFERED=1 python3 "$REPO_ROOT/scripts/e2e_s3_server.py" \
    --host 0.0.0.0 --port 9009 --dir "$S3_ROOT" \
    >"$TMP_DIR/s3server.log" 2>&1 &
  S3_PID=$!

  echo "==> Starting local SMB2 server on 0.0.0.0:$BACKEND_SMB_PORT..."
  # Prefer the uv cache: PyPI may be unreachable on a locked-down box, and the
  # cached impacket is what earlier runs used anyway.
  local -a smb_cmd=(uvx --from impacket smbserver.py)
  if uvx --offline --from impacket smbserver.py --help >/dev/null 2>&1; then
    smb_cmd=(uvx --offline --from impacket smbserver.py)
  fi
  PYTHONUNBUFFERED=1 "${smb_cmd[@]}" -smb2support -debug -ip 0.0.0.0 -port "$BACKEND_SMB_PORT" \
    -username "$SMB_USER" -password "$SMB_PASS" "$SMB_SHARE" "$SMB_ROOT" \
    >"$TMP_DIR/smbserver.log" 2>&1 &
  SMB_PID=$!

  for _ in $(seq 1 30); do
    if python3 -c "import socket; s=socket.create_connection(('127.0.0.1', $BACKEND_SMB_PORT), 0.5); s.close()" 2>/dev/null; then
      break
    fi
    sleep 0.5
  done

  if [[ "$CHAOS_MODE" == "1" ]]; then
    echo "==> Starting Chaos TCP proxy on 0.0.0.0:$SMB_PORT -> 127.0.0.1:$BACKEND_SMB_PORT (slow + mid-transfer disconnect)..."
    PYTHONUNBUFFERED=1 python3 "$REPO_ROOT/scripts/smb_chaos_proxy.py" \
      --listen-port "$SMB_PORT" \
      --target-port "$BACKEND_SMB_PORT" \
      --delay-ms 8 \
      --drop-after-bytes 524288 \
      --drop-count 1 \
      >"$TMP_DIR/chaos_proxy.log" 2>&1 &
    PROXY_PID=$!
    for _ in $(seq 1 30); do
      if python3 -c "import socket; s=socket.create_connection(('127.0.0.1', $SMB_PORT), 0.5); s.close()" 2>/dev/null; then
        return 0
      fi
      sleep 0.5
    done
    echo "ERROR: Chaos proxy failed to bind port $SMB_PORT" >&2
    exit 1
  fi
}

push_file() {
  local src="$1"
  local dst="$2"
  for attempt in 1 2 3; do
    if adb -s "$EMU_SERIAL" push "$src" "$dst" >/dev/null 2>&1; then
      return 0
    fi
    sleep 2
    adb -s "$EMU_SERIAL" shell "mkdir -p '$(dirname "$dst")'" >/dev/null 2>&1 || true
  done
  adb -s "$EMU_SERIAL" push "$src" "$dst" >/dev/null
}

seed_emulator_media() {
  if [[ "$CHAOS_MODE" == "1" ]]; then
    python3 "$REPO_ROOT/scripts/e2e_seed_media.py" "$SEED_DIR" --big-file
  else
    python3 "$REPO_ROOT/scripts/e2e_seed_media.py" "$SEED_DIR"
  fi

  local WA_ROOT="/sdcard/Android/media/com.whatsapp/WhatsApp"
  local WA_MEDIA="$WA_ROOT/Media"
  adb -s "$EMU_SERIAL" shell "rm -rf /sdcard/DCIM/Camera/* /sdcard/DCIM/Screenshots/* /sdcard/Pictures/Screenshots/* '/sdcard/DCIM/Screen recordings/'* /sdcard/Movies/Screenrecords/* '/sdcard/Pictures/WhatsApp Images/'* '$WA_ROOT' /sdcard/Recordings/* /sdcard/Documents/* /sdcard/DJI /sdcard/Download/random_download.jpg && mkdir -p /sdcard/DCIM/Camera /sdcard/Pictures/Screenshots /sdcard/Movies/Screenrecords '$WA_MEDIA/WhatsApp Images' '$WA_MEDIA/WhatsApp Video/Sent' '$WA_MEDIA/WhatsApp Voice Notes/202218' '$WA_MEDIA/WhatsApp Documents' '$WA_ROOT/Databases' '$WA_ROOT/Backups' '/sdcard/Recordings/Voice Recorder' /sdcard/Documents /sdcard/DJI/Media /sdcard/Download"

  # Place .nomedia inside WhatsApp Sent, Voice Notes, and Documents just like real Android!
  adb -s "$EMU_SERIAL" shell "touch '$WA_MEDIA/WhatsApp Video/Sent/.nomedia' '$WA_MEDIA/WhatsApp Voice Notes/.nomedia' '$WA_MEDIA/WhatsApp Documents/.nomedia'"

  push_file "$SEED_DIR/PTT-20220501-WA0001.opus" "$WA_MEDIA/WhatsApp Voice Notes/202218/PTT-20220501-WA0001.opus"
  push_file "$SEED_DIR/IMG_20230110_090000.jpg" "/sdcard/DCIM/Camera/IMG_20230110_090000.jpg"
  push_file "$SEED_DIR/IMG_20230110_090000_DUP.jpg" "/sdcard/DCIM/Camera/IMG_20230110_090000_DUP.jpg"
  push_file "$SEED_DIR/invoice_2023.pdf" "$WA_MEDIA/WhatsApp Documents/invoice_2023.pdf"
  push_file "$SEED_DIR/REC_20230412_100000.m4a" "/sdcard/Recordings/Voice Recorder/REC_20230412_100000.m4a"
  push_file "$SEED_DIR/Screenshot_20230705_110000.png" "/sdcard/Pictures/Screenshots/Screenshot_20230705_110000.png"
  push_file "$SEED_DIR/Screen_20230901_140000.mp4" "/sdcard/Movies/Screenrecords/Screen_20230901_140000.mp4"
  push_file "$SEED_DIR/notes_2024.txt" "/sdcard/Documents/notes_2024.txt"
  push_file "$SEED_DIR/VID-20240201-WA0002.mp4" "$WA_MEDIA/WhatsApp Video/Sent/VID-20240201-WA0002.mp4"
  push_file "$SEED_DIR/VID_20240315_120000.mp4" "/sdcard/DCIM/Camera/VID_20240315_120000.mp4"
  push_file "$SEED_DIR/drone_2024.mp4" "/sdcard/DJI/Media/drone_2024.mp4"
  push_file "$SEED_DIR/msgstore.db.crypt15" "$WA_ROOT/Databases/msgstore.db.crypt15"
  push_file "$SEED_DIR/wa.db.crypt15" "$WA_ROOT/Backups/wa.db.crypt15"
  push_file "$SEED_DIR/IMG-20250620-WA0003.jpg" "$WA_MEDIA/WhatsApp Images/IMG-20250620-WA0003.jpg"
  push_file "$SEED_DIR/random_download.jpg" "/sdcard/Download/random_download.jpg"

  adb -s "$EMU_SERIAL" shell "touch -t 202205010800.00 '$WA_MEDIA/WhatsApp Voice Notes/202218/PTT-20220501-WA0001.opus'"
  adb -s "$EMU_SERIAL" shell "touch -t 202301100900.00 /sdcard/DCIM/Camera/IMG_20230110_090000.jpg"
  adb -s "$EMU_SERIAL" shell "touch -t 202301110900.00 /sdcard/DCIM/Camera/IMG_20230110_090000_DUP.jpg"
  adb -s "$EMU_SERIAL" shell "touch -t 202302140930.00 '$WA_MEDIA/WhatsApp Documents/invoice_2023.pdf'"
  adb -s "$EMU_SERIAL" shell "touch -t 202304121000.00 '/sdcard/Recordings/Voice Recorder/REC_20230412_100000.m4a'"
  adb -s "$EMU_SERIAL" shell "touch -t 202307051100.00 /sdcard/Pictures/Screenshots/Screenshot_20230705_110000.png"
  adb -s "$EMU_SERIAL" shell "touch -t 202309011400.00 /sdcard/Movies/Screenrecords/Screen_20230901_140000.mp4"
  adb -s "$EMU_SERIAL" shell "touch -t 202401201015.00 /sdcard/Documents/notes_2024.txt"
  adb -s "$EMU_SERIAL" shell "touch -t 202402011130.00 '$WA_MEDIA/WhatsApp Video/Sent/VID-20240201-WA0002.mp4'"
  adb -s "$EMU_SERIAL" shell "touch -t 202403151200.00 /sdcard/DCIM/Camera/VID_20240315_120000.mp4"
  adb -s "$EMU_SERIAL" shell "touch -t 202405101600.00 /sdcard/DJI/Media/drone_2024.mp4"
  adb -s "$EMU_SERIAL" shell "touch -t 202406010300.00 '$WA_ROOT/Databases/msgstore.db.crypt15'"
  adb -s "$EMU_SERIAL" shell "touch -t 202406020300.00 '$WA_ROOT/Backups/wa.db.crypt15'"
  adb -s "$EMU_SERIAL" shell "touch -t 202506201800.00 '$WA_MEDIA/WhatsApp Images/IMG-20250620-WA0003.jpg'"
  adb -s "$EMU_SERIAL" shell "touch -t 202101010800.00 /sdcard/Download/random_download.jpg"
  adb -s "$EMU_SERIAL" shell "content call --uri content://media/ --method scan_volume --arg external_primary" >/dev/null 2>&1 || true
  sleep 3
}

seed_emulator_snapshots() {
  echo "==> Seeding synthetic Contact, SMS, and Call Log for Device Snapshots E2E..."
  # 1. Seed synthetic Contact via ContactsContract
  adb -s "$EMU_SERIAL" shell "content delete --uri content://com.android.contacts/raw_contacts --where \"account_name='uback_e2e'\"" >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell "content insert --uri content://com.android.contacts/raw_contacts --bind account_name:s:uback_e2e --bind account_type:s:com.uback.e2e" >/dev/null
  local raw_id
  raw_id="$(adb -s "$EMU_SERIAL" shell "content query --uri content://com.android.contacts/raw_contacts --projection _id --where \"account_name='uback_e2e'\"" | sed -n 's/.*_id=\([0-9][0-9]*\).*/\1/p' | tail -n 1 | tr -d '\r')"
  if [[ -z "$raw_id" ]]; then
    echo "FAIL: Could not seed synthetic raw_contact on emulator" >&2
    exit 1
  fi
  adb -s "$EMU_SERIAL" shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw_id --bind mimetype:s:vnd.android.cursor.item/name --bind 'data1:s:UBack Test Contact'" >/dev/null
  adb -s "$EMU_SERIAL" shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw_id --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:+15550109999 --bind data2:i:2" >/dev/null

  # 2. Seed synthetic SMS via Emulator telephony console
  adb -s "$EMU_SERIAL" emu sms send 5550101234 "UBack E2E SMS Payload" >/dev/null
  for _ in $(seq 1 15); do
    if adb -s "$EMU_SERIAL" shell "content query --uri content://sms --projection body" 2>/dev/null | grep -q "UBack E2E SMS Payload"; then
      break
    fi
    sleep 1
  done

  # 3. Seed synthetic Call Log entry
  adb -s "$EMU_SERIAL" shell "content delete --uri content://call_log/calls --where \"number='5550109876'\"" >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell "content insert --uri content://call_log/calls --bind number:s:5550109876 --bind date:l:1700000000000 --bind duration:i:42 --bind type:i:1" >/dev/null
}

grant_permissions() {
  adb -s "$EMU_SERIAL" shell pm grant "$PKG" android.permission.READ_MEDIA_IMAGES >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell pm grant "$PKG" android.permission.READ_MEDIA_VIDEO >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell pm grant "$PKG" android.permission.READ_MEDIA_AUDIO >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell pm grant "$PKG" android.permission.READ_CONTACTS >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell pm grant "$PKG" android.permission.READ_SMS >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell pm grant "$PKG" android.permission.READ_CALL_LOG >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell appops set "$PKG" MANAGE_EXTERNAL_STORAGE allow >/dev/null 2>&1 || true
}

verify_emulator_cleanup() {
  local WA_MEDIA="/sdcard/Android/media/com.whatsapp/WhatsApp/Media"
  for f in \
    "$WA_MEDIA/WhatsApp Voice Notes/202218/PTT-20220501-WA0001.opus" \
    "/sdcard/DCIM/Camera/IMG_20230110_090000.jpg" \
    "/sdcard/DCIM/Camera/IMG_20230110_090000_DUP.jpg" \
    "$WA_MEDIA/WhatsApp Documents/invoice_2023.pdf" \
    "/sdcard/Recordings/Voice Recorder/REC_20230412_100000.m4a" \
    "/sdcard/Pictures/Screenshots/Screenshot_20230705_110000.png" \
    "/sdcard/Movies/Screenrecords/Screen_20230901_140000.mp4" \
    "/sdcard/Documents/notes_2024.txt" \
    "$WA_MEDIA/WhatsApp Video/Sent/VID-20240201-WA0002.mp4" \
    "/sdcard/DCIM/Camera/VID_20240315_120000.mp4" \
    "/sdcard/DJI/Media/drone_2024.mp4" \
    "$WA_MEDIA/WhatsApp Images/IMG-20250620-WA0003.jpg"; do
    if adb -s "$EMU_SERIAL" shell "test -e '$f'" 2>/dev/null; then
      echo "FAIL: Crop Mode did not delete local file $f" >&2
      exit 1
    fi
  done

  if ! adb -s "$EMU_SERIAL" shell "test -e '/sdcard/Download/random_download.jpg'" 2>/dev/null; then
    echo "FAIL: Opt-in Download file was unexpectedly removed!" >&2
    exit 1
  fi

  # Verify Crop Mode NEVER deleted read-only WhatsApp Databases & Backups
  local WA_ROOT="/sdcard/Android/media/com.whatsapp/WhatsApp"
  for ro_file in \
    "$WA_ROOT/Databases/msgstore.db.crypt15" \
    "$WA_ROOT/Backups/wa.db.crypt15"; do
    if ! adb -s "$EMU_SERIAL" shell "test -e '$ro_file'" 2>/dev/null; then
      echo "FAIL: Crop Mode unexpectedly deleted read-only WhatsApp DB file: $ro_file" >&2
      exit 1
    fi
  done

  # Verify Crop Mode NEVER deleted real Contacts, SMS, or Call Logs
  if ! adb -s "$EMU_SERIAL" shell "content query --uri content://com.android.contacts/data --projection data1" 2>/dev/null | grep -q "UBack Test Contact"; then
    echo "FAIL: Crop Mode unexpectedly affected Contacts!" >&2
    exit 1
  fi
  if ! adb -s "$EMU_SERIAL" shell "content query --uri content://sms --projection body" 2>/dev/null | grep -q "UBack E2E SMS Payload"; then
    echo "FAIL: Crop Mode unexpectedly affected SMS!" >&2
    exit 1
  fi
  if ! adb -s "$EMU_SERIAL" shell "content query --uri content://call_log/calls --projection number" 2>/dev/null | grep -q "5550109876"; then
    echo "FAIL: Crop Mode unexpectedly affected Call Logs!" >&2
    exit 1
  fi
  if ! adb -s "$EMU_SERIAL" logcat -d -s UBack:I 2>/dev/null | grep -q "single-pass=true, buffer="; then
    echo "FAIL: Expected single-pass hash-while-uploading + dynamic buffer sizing in logcat!" >&2
    exit 1
  fi
  echo "OK: Crop Mode left opt-in Downloads, read-only WhatsApp DBs, Contacts, SMS, and Call Logs intact on device (single-pass hash+upload & dynamic buffer verified)."
}

ensure_emulator
start_smb_server
seed_emulator_media
seed_emulator_snapshots

APP_VERSION="$(python3 -c "from pathlib import Path; import sys; sys.path.insert(0, '$REPO_ROOT/scripts'); import parse_config; print(parse_config.read_pubspec_version(Path('$REPO_ROOT')))")"
BUILD_DATE="$(python3 -c "from pathlib import Path; import sys; sys.path.insert(0, '$REPO_ROOT/scripts'); import parse_config; print(parse_config.read_build_date(Path('$REPO_ROOT')))")"
GIT_SHA="$(python3 -c "from pathlib import Path; import sys; sys.path.insert(0, '$REPO_ROOT/scripts'); import parse_config; print(parse_config.read_git_sha(Path('$REPO_ROOT')))")"

DART_DEFINES=(
  "--dart-define=UBACK_SMB_HOST=10.0.2.2"
  "--dart-define=UBACK_SMB_PORT=$SMB_PORT"
  "--dart-define=UBACK_SMB_SHARE=$SMB_SHARE"
  "--dart-define=UBACK_SMB_BASE_PATH=$SMB_BASE_PATH"
  "--dart-define=UBACK_SMB_USERNAME=$SMB_USER"
  "--dart-define=UBACK_SMB_PASSWORD=$SMB_PASS"
  "--dart-define=UBACK_SMB_DOMAIN="
  "--dart-define=UBACK_WHATSAPP_KEY=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
  "--dart-define=UBACK_E2E_DEVICE_OVERRIDE=rodrigo"
  "--dart-define=UBACK_APP_VERSION=$APP_VERSION"
  "--dart-define=UBACK_BUILD_DATE=$BUILD_DATE"
  "--dart-define=UBACK_GIT_SHA=$GIT_SHA"
)

cd "$REPO_ROOT/android"
flutter build apk --debug --target-platform=android-x64 "${DART_DEFINES[@]}"
APK_PATH="$REPO_ROOT/android/build/app/outputs/flutter-apk/app-debug.apk"
adb -s "$EMU_SERIAL" install -r "$APK_PATH"

# `flutter test` uninstalls the app when it finishes, so every reset must
# reinstall first: otherwise `pm clear` and the permission grants silently no-op
# and the next test launches without media access.
reset_app_state() {
  adb -s "$EMU_SERIAL" install -r "$APK_PATH" >/dev/null 2>&1 || true
  adb -s "$EMU_SERIAL" shell pm clear "$PKG" >/dev/null 2>&1 || true
  grant_permissions
}

reset_app_state

# Focused, non-destructive source-catalog E2E first (classification, toggles,
# custom-folder lifecycle), then a clean state for the full backup E2E.
# UBACK_E2E_FOCUSED=0 skips it (useful when iterating on the full run).
if [[ "${UBACK_E2E_FOCUSED:-1}" == "1" ]]; then
  flutter test integration_test/source_tree_e2e_test.dart -d "$EMU_SERIAL" "${DART_DEFINES[@]}"
  reset_app_state
fi

# UBACK_E2E_SETUP_ONLY=1 stops here with the emulator, seeds and app ready,
# so a single test file can be re-run without booting/seeding again.
if [[ "${UBACK_E2E_SETUP_ONLY:-0}" == "1" ]]; then
  echo "==> Setup only: emulator $EMU_SERIAL is ready; keeping it running."
  KEEP_EMULATOR=1
  exit 0
fi

flutter test integration_test/app_e2e_test.dart -d "$EMU_SERIAL" "${DART_DEFINES[@]}"

python3 "$REPO_ROOT/scripts/e2e_verify_smb.py" "$SMB_ROOT/$SMB_BASE_PATH/rodrigo" "$SEED_DIR"
verify_emulator_cleanup

echo "==> ALL E2E EMULATOR INTEGRATION CHECKS PASSED!"
