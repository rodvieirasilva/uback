"""Unit tests for the per-phone APK build helpers (build_device_apks)."""

from __future__ import annotations

import os
from pathlib import Path
import sys
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import build_device_apks  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class BuildDeviceApksTest(TempRepoCase):
    def test_discover_phone_configs_finds_only_phone_profiles(self) -> None:
        for name in (
            "config.rodrigo.local.toml",
            "config.jaqueline.local.toml",
            "config.toml",
            "config.example.toml",
            "config.notes.txt",
        ):
            (self.root / name).write_text("")
        self.assertEqual(
            sorted(build_device_apks.discover_phone_configs(self.root)),
            ["jaqueline", "rodrigo"],
        )

    def test_resolve_whatsapp_key_prefers_explicit_env_then_folder(self) -> None:
        key_envs = {
            "WHATSAPP_64DIGI_phone-folder": "from-folder",
            "WHATSAPP_64DIGI_phone": "from-phone",
        }
        config = {"device": {"folder": "phone-folder"}}
        self.assertEqual(
            build_device_apks.resolve_whatsapp_key("phone", config, key_envs),
            ("from-folder", "WHATSAPP_64DIGI_phone-folder"),
        )

        config = {
            "device": {
                "folder": "phone-folder",
                "whatsapp_key_env": "WHATSAPP_64DIGI_phone",
            }
        }
        self.assertEqual(
            build_device_apks.resolve_whatsapp_key("phone", config, key_envs),
            ("from-phone", "WHATSAPP_64DIGI_phone"),
        )

    def test_resolve_whatsapp_key_returns_none_when_no_key_configured(self) -> None:
        config = {"device": {"folder": "phone-folder"}}
        self.assertEqual(build_device_apks.resolve_whatsapp_key("phone", config, {}), (None, ""))

    def test_load_whatsapp_key_envs_reads_credentials_file(self) -> None:
        creds = self.root / ".credentials"
        creds.write_text(
            "# comment\nexport WHATSAPP_64DIGI_phone_a=aaa\n"
            "WHATSAPP_64DIGI_phone_b = \"bbb\"\nOTHER_SECRET=ccc\n"
        )
        with mock.patch.dict(os.environ, {}, clear=True):
            found = build_device_apks.load_whatsapp_key_envs(creds)
        self.assertEqual(found, {"WHATSAPP_64DIGI_phone_a": "aaa", "WHATSAPP_64DIGI_phone_b": "bbb"})

    def test_discover_phone_dirs_ignores_base(self) -> None:
        root = self.root / "configs"
        (root / "base").mkdir(parents=True)
        (root / "phone-a").mkdir()
        (root / "phone-b").mkdir()
        self.assertEqual(
            set(build_device_apks.discover_phone_dirs(root)),
            {"phone-a", "phone-b"},
        )
        self.assertEqual(build_device_apks.discover_phone_dirs(self.root / "missing"), {})
