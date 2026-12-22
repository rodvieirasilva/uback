"""Unit tests for destination defines (config_defines.destinations)."""

from __future__ import annotations

import json
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import parse_config  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class DestinationsTest(TempRepoCase):
    def test_build_defines_emits_declared_destination_list(self) -> None:
        config_path = self.root / "config.toml"
        config_path.write_text(
            '[[destinations]]\n'
            'type = "smb_nas"\n'
            'name = "NAS"\n'
            'enabled = true\n'
            'host = "192.0.2.10"\n'
            'share = "backup"\n'
            'username = "user"\n'
            'password = "pw"\n'
            '\n'
            '[[destinations]]\n'
            'type = "s3"\n'
            'name = "Cloud"\n'
            'enabled = false\n'
            'host = "https://s3.example.com"\n'
            'share = "bucket"\n'
            'domain = "us-east-1"\n'
        )
        defines = parse_config.build_defines(self.root, parse_config.load_config(config_path))
        destinations = json.loads(defines["UBACK_DESTINATIONS"])
        self.assertEqual([d["name"] for d in destinations], ["NAS", "Cloud"])
        self.assertEqual(destinations[0]["port"], 445)
        self.assertEqual(destinations[0]["basePath"], "")
        self.assertFalse(destinations[1]["enabled"])
        self.assertEqual(destinations[1]["domain"], "us-east-1")

    def test_legacy_smb_table_still_emits_smb_defines(self) -> None:
        defines = parse_config.build_defines(
            self.root,
            {
                "destination": {"type": "smb_nas"},
                "smb": {
                    "host": "nas",
                    "port": 1445,
                    "share": "safe",
                    "base_path": "phones",
                    "username": "u",
                    "password": "p",
                    "domain": "d",
                    "parallel_enabled": True,
                },
            },
        )
        self.assertEqual(defines["UBACK_DESTINATION_TYPE"], "smb_nas")
        self.assertEqual(defines["UBACK_SMB_HOST"], "nas")
        self.assertEqual(defines["UBACK_SMB_PORT"], "1445")
        self.assertEqual(defines["UBACK_SMB_PARALLEL"], "true")
