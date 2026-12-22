"""Shared constants for the UBack build, test and deploy scripts."""

from __future__ import annotations

APP_ID = "uback.rodvieirasilva.github.io"

# Gitignored native defaults asset written by parse_config.py.
DEFAULTS_ASSET = "android/src/main/assets/uback-defaults.json"

DEFAULT_SMB_PORT = 445
DEFAULT_SMB_BASE_PATH = "safe/local/phone"

# Test-only WhatsApp fixture key (never a real backup key): 4 x 16 hex chars.
E2E_WHATSAPP_FIXTURE_KEY = "0123456789abcdef" * 4

E2E_SMB_PORT = 4455
E2E_S3_PORT = 9009
