"""Unit tests for parse_config.py merging, profiles and the CLI."""

from __future__ import annotations

import json
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import parse_config  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


BASE_TOML = """
[destination]
type = "smb_nas"

[smb]
host = "192.0.2.10"
share = "backup"
base_path = "phones"
username = "user"
password = "pw"

[device]
folder = "base-device"

[telegram]
enabled = true
api_id = "123"
api_hash = "hash"

[profiles.phone_a]
enable_telegram = false

[profiles.phone_a.device]
folder = "phone-a"

[profiles.phone_a.smb]
parallel_enabled = true

[profiles.phone_b.sources]
exporters = [{ type = "app", id = "camera.images", group = "photos", enabled = true }]

[profiles.phone_b.sources.groups.camera]
name = "Camera"

[profiles.phone_b.sources.groups.photos]
name = "Photos"
parent = "camera"
"""


class ParseConfigTest(TempRepoCase):
    def setUp(self) -> None:
        super().setUp()
        self.config_path = self.root / "config.toml"
        self.config_path.write_text(BASE_TOML)

    def test_deep_merge_keeps_base_and_replaces_plain_lists(self) -> None:
        merged = parse_config.deep_merge(
            {"a": {"b": 1, "c": [1, 2]}, "d": "x"},
            {"a": {"c": [3], "e": True}},
        )
        self.assertEqual(merged, {"a": {"b": 1, "c": [3], "e": True}, "d": "x"})

    def test_load_config_merges_profile_and_legacy_telegram_flag(self) -> None:
        data = parse_config.load_config(self.config_path, "phone_a")
        self.assertEqual(data["device"]["folder"], "phone-a")
        self.assertEqual(data["smb"]["host"], "192.0.2.10")
        self.assertTrue(data["smb"]["parallel_enabled"])
        self.assertFalse(data["telegram"]["enabled"])
        self.assertEqual(data["telegram"]["api_id"], "123")

    def test_schema_version_is_validated(self) -> None:
        self.config_path.write_text('schema_version = 1\n[device]\nfolder = "p"\n')
        self.assertEqual(parse_config.load_config(self.config_path)["device"]["folder"], "p")

        self.config_path.write_text('schema_version = 2\n')
        with self.assertRaises(ValueError):
            parse_config.load_config(self.config_path)

        self.config_path.write_text('schema_version = "x"\n')
        with self.assertRaises(ValueError):
            parse_config.load_config(self.config_path)

    def test_cli_rejects_a_newer_schema(self) -> None:
        self.config_path.write_text('schema_version = 99\n')
        out = self.root / "out.json"
        self.assertEqual(
            parse_config.main(["--config", str(self.config_path), "--out", str(out)]),
            1,
        )
        self.assertFalse(out.exists())

    def test_load_config_without_profile_keeps_base(self) -> None:
        data = parse_config.load_config(self.config_path, "")
        self.assertEqual(data["device"]["folder"], "base-device")
        self.assertTrue(data["telegram"]["enabled"])

    def test_resolve_config_path_relative_and_absolute(self) -> None:
        self.assertEqual(
            parse_config.resolve_config_path(self.root, "config.x.local.toml"),
            self.root / "config.x.local.toml",
        )
        abs_path = self.root / "elsewhere.toml"
        self.assertEqual(parse_config.resolve_config_path(self.root, str(abs_path)), abs_path)


class LayeredConfigTest(TempRepoCase):
    """configs/base + configs/<phone> merging (docs/SOURCES.md)."""

    def setUp(self) -> None:
        super().setUp()
        self.configs = self.root / "configs"
        (self.configs / "base").mkdir(parents=True)
        (self.configs / "phone").mkdir()
        (self.configs / "base" / "00-device.toml").write_text('[device]\nfolder = "shared"\n')
        (self.configs / "base" / "10-services.toml").write_text(
            '[telegram]\nenabled = true\napi_id = "1"\n'
        )
        (self.configs / "phone" / "00-device.toml").write_text('[device]\nfolder = "phone"\n')
        (self.configs / "phone" / "20-telegram.json").write_text(
            json.dumps({"telegram": {"api_id": "2"}})
        )

    def test_merge_config_dir_reads_toml_and_json_in_order(self) -> None:
        merged = parse_config.merge_config_dir(self.configs / "base")
        self.assertEqual(merged["device"]["folder"], "shared")
        self.assertEqual(merged["telegram"]["api_id"], "1")

    def test_merge_config_dir_is_empty_for_missing_dir(self) -> None:
        self.assertEqual(parse_config.merge_config_dir(self.configs / "missing"), {})

    def test_load_config_merges_base_then_profile(self) -> None:
        data = parse_config.load_config(Path(), "phone", configs_dir=self.configs)
        self.assertEqual(data["device"]["folder"], "phone")
        self.assertEqual(data["telegram"]["api_id"], "2")
        self.assertTrue(data["telegram"]["enabled"])

    def test_load_config_without_profile_keeps_base(self) -> None:
        data = parse_config.load_config(Path(), "", configs_dir=self.configs)
        self.assertEqual(data["device"]["folder"], "shared")

    def test_profile_merges_provider_lists_by_id(self) -> None:
        config_path = self.root / "config.toml"
        config_path.write_text(
            "[[sources.providers]]\n"
            'id = "camera.images"\n'
            'type = "media"\n'
            'paths = ["DCIM/Camera"]\n'
            "\n"
            "[[sources.providers]]\n"
            'id = "screenshots"\n'
            'type = "media"\n'
            'paths = ["DCIM/Screenshots"]\n'
            "\n"
            "[[profiles.phone.sources.providers]]\n"
            'id = "camera.images"\n'
            'media_types = ["image"]\n'
            "\n"
            "[[profiles.phone.sources.providers]]\n"
            'id = "downloads"\n'
            'type = "folder"\n'
            'paths = ["Download"]\n'
        )
        data = parse_config.load_config(config_path, "phone")
        providers = data["sources"]["providers"]  # type: ignore[index]
        self.assertEqual(
            [provider["id"] for provider in providers],
            ["camera.images", "screenshots", "downloads"],
        )
        camera = providers[0]
        self.assertEqual(camera["paths"], ["DCIM/Camera"])
        self.assertEqual(camera["media_types"], ["image"])
        self.assertEqual(camera["type"], "media")
        self.assertEqual(providers[1]["paths"], ["DCIM/Screenshots"])

    def test_non_id_lists_are_still_replaced(self) -> None:
        self.assertEqual(
            parse_config.deep_merge([{"name": "a"}], [{"name": "b"}]),
            [{"name": "b"}],
        )
