"""Unit tests for [sources.defaults] (config_defines.source_defaults)."""

from __future__ import annotations

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from config_defines.source_defaults import source_defaults  # noqa: E402


class SourceDefaultsTest(unittest.TestCase):
    """[sources.defaults] carries per-type settings (whatsapp key, telegram)."""

    def test_defaults_by_type_from_list_form(self) -> None:
        defaults = source_defaults(
            {
                "sources": {
                    "defaults": [
                        {"type": "WhatsApp", "whatsapp_key_env": "WHATSAPP_64DIGI_x"},
                        {"type": "telegram", "api_id": "1"},
                        {"type": "whatsapp", "whatsapp_key": "abc"},
                    ]
                }
            }
        )
        self.assertEqual(defaults["whatsapp"]["whatsapp_key_env"], "WHATSAPP_64DIGI_x")
        self.assertEqual(defaults["whatsapp"]["whatsapp_key"], "abc")
        self.assertEqual(defaults["telegram"]["api_id"], "1")

    def test_defaults_by_type_from_table_form(self) -> None:
        defaults = source_defaults(
            {"sources": {"defaults": {"whatsapp": {"whatsapp_key_env": "Y"}}}}
        )
        self.assertEqual(defaults["whatsapp"]["whatsapp_key_env"], "Y")
