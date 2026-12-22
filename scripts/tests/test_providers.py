"""Unit tests for [[sources.providers]] normalization (docs/SOURCES.md)."""

from __future__ import annotations

import json
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import parse_config  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class ProvidersTest(TempRepoCase):
    """[[sources.providers]] normalization (docs/SOURCES.md)."""

    def test_defaults_are_derived_from_the_id(self) -> None:
        self.assertEqual(
            parse_config.normalize_providers(
                [{"id": "camera.images", "type": "Media", "paths": [" DCIM/Camera ", ""]}]
            ),
            [
                {
                    "id": "camera.images",
                    "type": "media",
                    "parent": "",
                    "name": "camera.images",
                    "paths": ["DCIM/Camera"],
                    "destination": "camera/images",
                    "mediaTypes": [],
                    "include": [],
                    "includeHidden": False,
                    "enabledByDefault": False,
                    "settings": "media",
                    "export": {"formatter": "", "template": ""},
                    "variants": [],
                    "overrides": {},
                }
            ],
        )

    def test_explicit_fields_and_filters_are_kept(self) -> None:
        providers = parse_config.normalize_providers(
            [
                {
                    "id": "custom.dji",
                    "type": "folder",
                    "parent": "media",
                    "name": "DJI Drone",
                    "paths": ["DJI/Media"],
                    "destination": "custom/dji-drone",
                    "media_types": ["Image", "VIDEO"],
                    "include": ["*.mp4"],
                    "include_hidden": True,
                    "enabled_by_default": True,
                    "settings": "folder-work",
                    "export": {"formatter": "Mirror", "template": "{destination}/{relpath}"},
                    "variants": [{"name": "rclone", "engine": "RCLONE", "formatter": "template"}],
                }
            ]
        )[0]
        self.assertEqual(providers["parent"], "media")
        self.assertEqual(providers["name"], "DJI Drone")
        self.assertEqual(providers["destination"], "custom/dji-drone")
        self.assertEqual(providers["mediaTypes"], ["image", "video"])
        self.assertEqual(providers["include"], ["*.mp4"])
        self.assertTrue(providers["includeHidden"])
        self.assertTrue(providers["enabledByDefault"])
        self.assertEqual(providers["settings"], "folder-work")
        self.assertEqual(providers["export"], {"formatter": "mirror", "template": "{destination}/{relpath}"})
        self.assertEqual(providers["variants"][0]["engine"], "rclone")

    def test_duplicate_id_is_rejected(self) -> None:
        with self.assertRaisesRegex(ValueError, "duplicate id"):
            parse_config.normalize_providers(
                [
                    {"id": "camera.images", "type": "media", "paths": ["DCIM/Camera"]},
                    {"id": "camera.images", "type": "media", "paths": ["DCIM/Camera"]},
                ]
            )

    def test_missing_id_is_rejected(self) -> None:
        with self.assertRaisesRegex(ValueError, "id is required"):
            parse_config.normalize_providers([{"type": "group"}])

    def test_unknown_type_is_rejected(self) -> None:
        with self.assertRaisesRegex(ValueError, "unknown type"):
            parse_config.normalize_providers([{"id": "x", "type": "magic"}])

    def test_folder_types_require_paths(self) -> None:
        with self.assertRaisesRegex(ValueError, "paths are required"):
            parse_config.normalize_providers([{"id": "x", "type": "folder"}])
        # Groups and providers backed by an app API need no path.
        self.assertEqual(
            len(parse_config.normalize_providers([{"id": "g", "type": "group"}])),
            1,
        )

    def test_unknown_provider_keys_are_kept_as_overrides(self) -> None:
        provider = parse_config.normalize_providers(
            [
                {
                    "id": "whatsapp.received.images",
                    "type": "folder",
                    "paths": ["x"],
                    "whatsapp_key": "per-provider",
                    "enabled": False,
                }
            ]
        )[0]
        self.assertEqual(
            provider["overrides"],
            {"whatsapp_key": "per-provider", "enabled": False},
        )

    def test_build_defines_emits_normalized_providers(self) -> None:
        config_path = self.root / "config.toml"
        config_path.write_text(
            "[[sources.providers]]\n"
            'id = "whatsapp.received.images"\n'
            'type = "folder"\n'
            'parent = "whatsapp.received"\n'
            'paths = ["Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"]\n'
            'media_types = ["image"]\n'
        )
        defines = parse_config.build_defines(
            self.root, parse_config.load_config(config_path)
        )
        providers = json.loads(defines["UBACK_SOURCE_TREE"])["providers"]
        self.assertEqual(providers[0]["id"], "whatsapp.received.images")
        self.assertEqual(providers[0]["parent"], "whatsapp.received")
        self.assertEqual(providers[0]["destination"], "whatsapp/received/images")
        self.assertEqual(providers[0]["mediaTypes"], ["image"])
