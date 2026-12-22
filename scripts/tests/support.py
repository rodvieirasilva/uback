"""Shared fixtures for the script unit tests."""

from __future__ import annotations

from pathlib import Path
import tempfile
import unittest


class TempRepoCase(unittest.TestCase):
    """A temporary repo root with a fake Android version file."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "android").mkdir()
        (self.root / "android" / "pubspec.yaml").write_text("name: uback\nversion: 1.4.2+7\n")

    def tearDown(self) -> None:
        self.tmp.cleanup()
