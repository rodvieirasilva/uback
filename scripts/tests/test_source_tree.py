"""Unit tests for the source tree (config_defines.source_tree)."""

from __future__ import annotations

import json
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from config_defines.source_tree import build_source_tree  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class SourceTreeTest(TempRepoCase):
    def test_groups_and_exporters_are_emitted(self) -> None:
        tree = build_source_tree(
            {
                "groups": {
                    "camera": {"name": "Camera"},
                    "photos": {"name": "Photos", "parent": "camera"},
                },
                "exporters": [
                    {"type": "app", "id": "camera.images", "group": "photos", "enabled": True}
                ],
            }
        )
        self.assertEqual(
            tree["groups"],
            [
                {"id": "camera", "name": "Camera", "parent": ""},
                {"id": "photos", "name": "Photos", "parent": "camera"},
            ],
        )
        self.assertEqual(tree["exporters"][0]["id"], "camera.images")
        self.assertEqual(tree["exporters"][0]["group"], "photos")
        self.assertNotIn("providers", tree)

    def test_empty_sources_produce_an_empty_tree(self) -> None:
        self.assertEqual(build_source_tree({}), {})
