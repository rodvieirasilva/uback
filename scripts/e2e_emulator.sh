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
  if [[ -n "${ASSET:-}" ]]; then
    if [[ -f "${ASSET_BACKUP:-}" ]]; then
      cp "$ASSET_BACKUP" "$ASSET"
    else
      rm -f "$ASSET"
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
  # The guest network can come up after boot_completed: wait until it has an
  # IPv4 default route, otherwise SMB/S3 tests fail with ENETUNREACH (Java then
  # tries an IPv6 socket with no route).
  for _ in $(seq 1 60); do
    if adb -s "$EMU_SERIAL" shell "ip -4 route | grep -q '^default'" >/dev/null 2>&1; then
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

ensure_emulator
start_smb_server
seed_emulator_media
seed_emulator_snapshots

# Test-only key (never a real backup key): repeated pattern, not a secret literal.
E2E_WA_FIXTURE_HEX="$(printf '0123456789abcdef%.0s' 1 2 3 4)"
ASSET="$REPO_ROOT/android/src/main/assets/uback-defaults.json"
ASSET_BACKUP="$TMP_DIR/uback-defaults.json.bak"
if [[ -f "$ASSET" ]]; then cp "$ASSET" "$ASSET_BACKUP"; fi

# E2E build defaults: the same values the old dart-defines injected. Written to
# the gitignored asset, then restored by the cleanup trap.
cat > "$TMP_DIR/e2e-config.toml" <<EOF
[device]
folder = "rodrigo"

[[destinations]]
type = "smb_nas"
name = "E2E NAS"
enabled = true
host = "10.0.2.2"
port = $SMB_PORT
share = "$SMB_SHARE"
base_path = "$SMB_BASE_PATH"
username = "$SMB_USER"
password = "$SMB_PASS"
domain = ""

[whatsapp]
backup_key_64 = "$E2E_WA_FIXTURE_HEX"
EOF
python3 "$REPO_ROOT/scripts/parse_config.py" --config "$TMP_DIR/e2e-config.toml"

cd "$REPO_ROOT/android"
# One retry: the plugin/dependency resolution to Maven Central occasionally times
# out on CI runners ("Plugin org.jetbrains.kotlin.android ... was not found").
if ! ./gradlew assembleDebug assembleDebugAndroidTest \
  -Pkotlin.compiler.execution.strategy=in-process; then
  echo "==> Gradle build failed; retrying once (transient dependency resolution)..."
  ./gradlew assembleDebug assembleDebugAndroidTest \
    -Pkotlin.compiler.execution.strategy=in-process
fi

adb -s "$EMU_SERIAL" install -r build/outputs/apk/debug/app-debug.apk
adb -s "$EMU_SERIAL" install -r build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$EMU_SERIAL" shell pm clear "$PKG" >/dev/null 2>&1 || true
grant_permissions

# Emulator only: the phone is never targeted by the instrumented run.
OUTPUT="$(adb -s "$EMU_SERIAL" shell am instrument -w \
  -e whatsappKey "$E2E_WA_FIXTURE_HEX" \
  -e chaos "$CHAOS_MODE" \
  "$PKG.test/androidx.test.runner.AndroidJUnitRunner")"
echo "$OUTPUT"
grep -q "OK (" <<<"$OUTPUT"

echo "==> ALL E2E EMULATOR INSTRUMENTED CHECKS PASSED!"
