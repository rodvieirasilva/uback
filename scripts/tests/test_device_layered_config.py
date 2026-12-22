"""Unit tests for the layered config tree (device_config.layered_config)."""

from __future__ import annotations

from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import parse_config  # noqa: E402
from device_config import layered_config  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class DeviceConfigLayoutTest(TempRepoCase):
    """Splitting a phone config into configs/base + configs/<phone> files."""

    def test_split_sections_groups_concerns_and_drops_profiles(self) -> None:
        sections = layered_config.split_sections(
            {
                "device": {"folder": "p"},
                "destinations": [{"host": "nas"}],
                "telegram": {"enabled": True},
                "schedule": {"jobs": []},
                "selections": {"gallery": {}},
                "sources": {"providers": []},
                "backup": {"enabled_sources": []},
                "profiles": {"p": {}},
            }
        )
        self.assertEqual(set(sections["00-device"]), {"device"})
        self.assertEqual(set(sections["10-destination"]), {"destinations"})
        self.assertEqual(set(sections["20-services"]), {"telegram"})
        self.assertEqual(set(sections["30-schedule"]), {"schedule"})
        self.assertEqual(set(sections["40-selections"]), {"selections"})
        self.assertEqual(set(sections["50-sources"]), {"sources"})
        self.assertEqual(set(sections[layered_config.MISC_FILE]), {"backup"})

    def test_config_diff_keeps_only_changes(self) -> None:
        base = {"device": {"folder": "a"}, "telegram": {"enabled": True, "api_id": "1"}, "list": [1]}
        override = {
            "device": {"folder": "b"},
            "telegram": {"enabled": True, "api_id": "2"},
            "list": [1],
            "new": True,
        }
        self.assertEqual(
            layered_config.config_diff(base, override),
            {"device": {"folder": "b"}, "telegram": {"api_id": "2"}, "new": True},
        )

    def test_written_tree_round_trips_through_parse_config(self) -> None:
        base = {
            "device": {"folder": "shared"},
            "smb": {"host": "legacy"},
            "telegram": {"enabled": True, "api_id": "1"},
            "sources": {"providers": [{"id": "camera.images", "type": "media"}]},
        }
        phone = {
            "device": {"folder": "phone"},
            "destinations": [{"type": "smb_nas", "host": "nas", "password": "pw"}],
            "telegram": {"enabled": False, "api_id": "1"},
            "sources": {"providers": [{"id": "camera.images", "type": "media"}]},
            "schedule": {"jobs": [{"id": "daily"}]},
        }
        written = layered_config.write_config_tree(
            self.root / "configs", base, "phone", phone
        )
        self.assertTrue(written)
        for path in written:
            self.assertEqual(path.stat().st_mode & 0o777, 0o600)

        merged = parse_config.load_config(Path(), "phone", configs_dir=self.root / "configs")
        self.assertEqual(merged["device"]["folder"], "phone")
        self.assertFalse(merged["telegram"]["enabled"])
        self.assertNotIn("smb", merged)
        self.assertEqual(merged["schedule"]["jobs"], [{"id": "daily"}])
        self.assertEqual(merged["sources"]["providers"], [{"id": "camera.images", "type": "media"}])
