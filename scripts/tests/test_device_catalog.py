"""Unit tests for the source catalog data (device_config.device_catalog)."""

from __future__ import annotations

from pathlib import Path
import sys
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from device_config import device_catalog  # noqa: E402


class DeviceCatalogTest(unittest.TestCase):
    def test_used_groups_keeps_referenced_groups_and_ancestors(self) -> None:
        exporters = [{"group": "photos"}, {"group": "camera"}]
        groups = {
            "media": {"name": "Media"},
            "photos": {"name": "Photos", "parent": "media"},
            "camera": {"name": "Camera", "parent": "photos"},
            "unused": {"name": "Unused"},
        }
        with mock.patch.dict(device_catalog.GROUPS, groups, clear=True):
            used = device_catalog._used_groups(exporters)
        self.assertEqual(set(used), {"media", "photos", "camera"})
