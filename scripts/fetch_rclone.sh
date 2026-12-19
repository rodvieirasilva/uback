#!/usr/bin/env bash
# Fetches the pinned rclone arm64 release for the optional rclone transfer engine.
# The binary ships as jniLibs/arm64-v8a/librclone.so: Android 10+ only allows exec
# from the native library dir. Not committed - run `mise run fetch-rclone`.
set -euo pipefail

RCLONE_VERSION="1.76.1"
RCLONE_SHA256="3eef4b7ed3f71f9d8c37ab63939caafb35f61441819bb91c53b4ce5c1181c698"
URL="https://downloads.rclone.org/v${RCLONE_VERSION}/rclone-v${RCLONE_VERSION}-linux-arm64.zip"

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST_DIR="$REPO_ROOT/android/android/app/src/main/jniLibs/arm64-v8a"
DEST="$DEST_DIR/librclone.so"

if [[ -x "$DEST" ]]; then
  echo "rclone ${RCLONE_VERSION} already at ${DEST#"$REPO_ROOT"/}"
  exit 0
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "Downloading rclone v${RCLONE_VERSION} (arm64)..."
curl -fsSL --retry 3 -o "$TMP/rclone.zip" "$URL"
echo "${RCLONE_SHA256}  $TMP/rclone.zip" | sha256sum -c -

unzip -q "$TMP/rclone.zip" -d "$TMP"
mkdir -p "$DEST_DIR"
install -m 0755 "$TMP/rclone-v${RCLONE_VERSION}-linux-arm64/rclone" "$DEST"
echo "Installed ${DEST#"$REPO_ROOT"/} (rclone v${RCLONE_VERSION}, sha256 verified)"
