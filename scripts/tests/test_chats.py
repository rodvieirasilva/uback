"""Unit tests for chat defines (config_defines.chats)."""

from __future__ import annotations

import os
from pathlib import Path
import sys
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import parse_config  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class ChatDefinesTest(TempRepoCase):
    def test_whatsapp_key_override_from_env_is_used_without_touching_config(self) -> None:
        with mock.patch.dict(os.environ, {"UBACK_WHATSAPP_KEY_OVERRIDE": "  abcdef  "}):
            defines = parse_config.build_defines(self.root, {})
        self.assertEqual(defines["UBACK_WHATSAPP_KEY"], "abcdef")

    def test_source_defaults_override_legacy_chat_tables(self) -> None:
        defines = parse_config.build_defines(
            self.root,
            {
                "whatsapp": {"backup_key_64": "legacy"},
                "telegram": {"enabled": True, "api_id": "old"},
                "sources": {
                    "defaults": [
                        {"type": "whatsapp", "whatsapp_key": "new"},
                        {"type": "telegram", "enabled": False, "api_id": "new"},
                    ]
                },
            },
        )
        self.assertEqual(defines["UBACK_WHATSAPP_KEY"], "new")
        self.assertEqual(defines["UBACK_TELEGRAM_API_ID"], "new")
