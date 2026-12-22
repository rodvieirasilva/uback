"""Unit tests for the assembled native defaults (config_defines.defines)."""

from __future__ import annotations

import os
from pathlib import Path
import sys
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import parse_config  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class DefinesTest(TempRepoCase):
    def test_empty_config_has_empty_tree_key_and_destinations(self) -> None:
        with mock.patch.dict(os.environ, {}, clear=False):
            os.environ.pop("UBACK_WHATSAPP_KEY_OVERRIDE", None)
            defines = parse_config.build_defines(self.root, {})
        self.assertEqual(defines["UBACK_SOURCE_TREE"], "")
        self.assertEqual(defines["UBACK_DESTINATIONS"], "")
        self.assertEqual(defines["UBACK_WHATSAPP_KEY"], "")
        self.assertEqual(defines["UBACK_SCHEDULE_WIFI_ONLY"], "true")
        self.assertEqual(defines["UBACK_SCHEDULE_GALLERY_SYNC"], "true")
        self.assertEqual(defines["UBACK_SCHEDULE_ENABLED"], "false")
        self.assertEqual(defines["UBACK_RCLONE_VERIFY"], "files")

    def test_device_folder_version_and_profile_name(self) -> None:
        config_path = self.root / "config.toml"
        config_path.write_text('[device]\nfolder = "base-device"\n')
        defines = parse_config.build_defines(
            self.root, parse_config.load_config(config_path, ""), "phone_b"
        )
        self.assertEqual(defines["UBACK_DEVICE_FOLDER"], "base-device")
        self.assertEqual(defines["UBACK_APP_VERSION"], "1.4.2")
        self.assertEqual(defines["UBACK_PROFILE_NAME"], "phone_b")
