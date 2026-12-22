# shellcheck shell=bash
# Shared constants for the UBack shell scripts.
# Usage: source "$REPO_ROOT/scripts/lib/constants.sh"
# shellcheck disable=SC2034 # consumed by the scripts that source this file

APP_ID="uback.rodvieirasilva.github.io"

# Gitignored native defaults asset written by parse_config.py.
DEFAULTS_ASSET_REL="android/src/main/assets/uback-defaults.json"

DEFAULT_SMB_BASE_PATH="safe/local/phone"

# Test-only WhatsApp fixture key (never a real backup key): 4 x 16 hex chars.
E2E_WHATSAPP_FIXTURE_KEY="$(printf '0123456789abcdef%.0s' 1 2 3 4)"

E2E_SMB_PORT_DEFAULT=4455
E2E_S3_PORT=9009
