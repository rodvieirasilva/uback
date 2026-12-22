"""Unit tests for named selections (config_defines.selections)."""

from __future__ import annotations

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from config_defines.selections import build_selections  # noqa: E402


class SelectionsTest(unittest.TestCase):
    def test_selection_ids_names_sources_and_groups(self) -> None:
        selections = build_selections(
            {
                "selections": {
                    "gallery": {
                        "name": "Gallery",
                        "sources": [" camera.images ", "", "screenshots"],
                        "groups": ["camera", ""],
                    },
                    "unnamed": {},
                }
            }
        )
        self.assertEqual(selections[0]["id"], "sel.gallery")
        self.assertEqual(selections[0]["name"], "Gallery")
        self.assertEqual(selections[0]["sourceIds"], ["camera.images", "screenshots"])
        self.assertEqual(selections[0]["groups"], ["camera"])
        self.assertEqual(selections[1], {"id": "sel.unnamed", "name": "unnamed", "sourceIds": []})

    def test_missing_selections_is_empty(self) -> None:
        self.assertEqual(build_selections({}), [])
