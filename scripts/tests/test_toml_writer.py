"""Unit tests for the generated-profile TOML writer (device_config.toml_writer)."""

from __future__ import annotations

from pathlib import Path
import sys
import tomllib
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from device_config.toml_writer import dump_toml  # noqa: E402


class TomlWriterTest(unittest.TestCase):
    def test_dump_toml_round_trips_nested_tables_and_arrays(self) -> None:
        data = {
            "device": {"folder": "phone", "enabled": True, "port": 445},
            "destinations": [
                {"type": "smb_nas", "name": "NAS", "enabled": True, "host": "nas"},
                {"type": "s3", "name": "S3", "enabled": False},
            ],
            "sources": {
                "groups": {
                    "camera": {"name": "Camera"},
                    "photos": {"name": "Photos", "parent": "camera"},
                },
                "exporters": [
                    {"type": "app", "id": "camera.images", "group": "photos", "tags": ["a", "b"]},
                    {"type": "folder", "path": "DJI/Media"},
                ],
            },
        }
        parsed = tomllib.loads(dump_toml(data))
        self.assertEqual(parsed, data)

    def test_keys_that_are_not_bare_are_quoted(self) -> None:
        self.assertEqual(dump_toml({"a b": 1}), '"a b" = 1')
