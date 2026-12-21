"""Unit tests for the config JSON Schema generator and validator."""

from __future__ import annotations

import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import tomllib
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import config_schema  # noqa: E402
import generate_config_schema  # noqa: E402
import schema_validator  # noqa: E402
import validate_config  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[2]
EXAMPLE = REPO_ROOT / "config.example.toml"

FULL_TOML = """
schema_version = 1

[[destinations]]
type = "s3"
name = "Cloud"
enabled = false
host = "https://s3.example.com"
share = "uback"
base_path = "phones"
username = "access"
password = "secret"
domain = "us-east-1"

[device]
folder = "phone"
whatsapp_key_env = "WHATSAPP_64DIGI_phone"

[whatsapp]
backup_key_64 = ""
whatsapp_key = ""
enabled = true

[telegram]
enabled = true
api_id = 123
api_hash = "hash"
phone_number = 5511999999999
password = ""

[rclone]
enabled = true
path = ""
root = false
verify = "files"
args = ["--transfers", "16"]

[rootservice]
enabled = true

[schedule]
enabled = true
wifi_only = true
gallery_auto_sync = false
mode = "crop"
home_ssid = "home"

[[schedule.jobs]]
id = "daily"
days = [1, 2, 3]
hour = 23
minute = 30
recent_days = 2
selection = "everything"
batch_limit = 0
max_run_minutes = 0
mode = "copy"
engine = "rclone"
rclone_root = true
rclone_args = ["--max-age", "2d"]
rclone_verify = "folder"

[selections.gallery]
name = "Gallery"
sources = ["camera.images"]
groups = ["camera"]

[sources.groups.camera]
name = "Camera"
parent = ""

[[sources.exporters]]
group = "camera"
type = "app"
id = "camera.images"
name = "Images"
folder = "camera"
enabled = true
root = false
include_hidden = true
snapshot = false
include = ["*.jpg"]
media = ["image"]
parts = ["media"]

[[sources.providers]]
id = "camera.images"
type = "media"
parent = "camera"
name = "Images"
paths = ["DCIM/Camera"]
media_types = ["image"]
include = ["*.jpg"]
include_hidden = true
enabled_by_default = true
settings = "media"

[sources.providers.export]
formatter = "template"
template = "{destination}/{relpath}"

[[sources.providers.variants]]
name = "rclone"
engine = "rclone"
formatter = "mirror"

[sources.defaults.whatsapp]
whatsapp_key_env = "WHATSAPP_64DIGI_phone"

[profiles.phone]
enable_telegram = false

[profiles.phone.device]
folder = "phone-2"

[retention]
services = 5
custom = 0
"""


class ConfigSchemaTest(unittest.TestCase):
    def setUp(self) -> None:
        self.schema = config_schema.build_schema()
        self.validator = schema_validator.SchemaValidator(self.schema)

    def validate_text(self, text: str) -> list[str]:
        return self.validator.validate(tomllib.loads(text))

    def test_schema_is_draft_2020_12_with_reusable_defs(self) -> None:
        self.assertEqual(
            self.schema["$schema"], "https://json-schema.org/draft/2020-12/schema"
        )
        for name in ("destination", "exporter", "provider", "scheduleJob", "sourceDefault"):
            self.assertIn(name, self.schema["$defs"])

    def test_documented_example_is_valid(self) -> None:
        with EXAMPLE.open("rb") as handle:
            document = tomllib.load(handle)
        self.assertEqual(self.validator.validate(document), [])

    def test_full_config_is_valid(self) -> None:
        self.assertEqual(self.validate_text(FULL_TOML), [])

    def test_array_form_of_source_defaults_is_valid(self) -> None:
        errors = self.validate_text(
            '[[sources.defaults]]\ntype = "whatsapp"\nwhatsapp_key = "abc"\n'
        )
        self.assertEqual(errors, [])

    def test_unknown_keys_are_tolerated_where_the_runtime_ignores_them(self) -> None:
        self.assertEqual(self.validator.validate({"future": {"x": 1}}), [])
        self.assertEqual(
            self.validator.validate(
                {"destinations": [{"host": "nas", "share": "b", "future_key": 1}]}
            ),
            [],
        )

    def test_broken_config_reports_json_pointer_paths(self) -> None:
        errors = self.validate_text(
            '[[destinations]]\ntype = "smb_nas"\n'
            '[schedule]\njobs = [{ hour = 99 }]\n'
            '[[sources.providers]]\nid = "x"\ntype = "folder"\n'
        )
        text = "\n".join(errors)
        self.assertIn("/destinations/0", text)
        self.assertIn("host", text)
        self.assertIn("/schedule/jobs/0/hour", text)
        self.assertIn("/sources/providers/0", text)
        self.assertIn("paths", text)

    def test_s3_destination_requires_credentials(self) -> None:
        errors = self.validator.validate(
            {"destinations": [{"type": "s3", "host": "https://s3.example.com"}]}
        )
        text = "\n".join(errors)
        for key in ("share", "username", "password"):
            self.assertIn(key, text)

    def test_wrong_types_and_enums_report_paths(self) -> None:
        errors = self.validator.validate(
            {"telegram": {"enabled": "yes"}, "schedule": {"mode": "move"}}
        )
        text = "\n".join(errors)
        self.assertIn("/telegram/enabled", text)
        self.assertIn("/schedule/mode", text)

    def test_profiles_are_validated_as_nested_configs(self) -> None:
        self.assertEqual(
            self.validator.validate({"profiles": {"phone": {"device": {"folder": "x"}}}}),
            [],
        )
        errors = self.validator.validate(
            {"profiles": {"phone": {"schedule": {"mode": "move"}}}}
        )
        self.assertTrue(any("/profiles/phone/schedule/mode" in error for error in errors))


class GenerateConfigSchemaTest(unittest.TestCase):
    def test_check_passes_for_the_committed_schema(self) -> None:
        self.assertEqual(generate_config_schema.main(["--check"]), 0)

    def test_check_detects_a_stale_schema(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "config.schema.json"
            path.write_text(generate_config_schema.render_schema(), encoding="utf-8")
            self.assertEqual(
                generate_config_schema.main(["--check", "--schema", str(path)]), 0
            )
            path.write_text("{}\n", encoding="utf-8")
            self.assertEqual(
                generate_config_schema.main(["--check", "--schema", str(path)]), 1
            )


class ValidateConfigCliTest(unittest.TestCase):
    def test_default_target_is_the_documented_example(self) -> None:
        self.assertEqual(validate_config.main([]), 0)

    def test_json_config_is_validated(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "config.json"
            path.write_text(json.dumps({"device": {"folder": "phone"}}), encoding="utf-8")
            self.assertEqual(validate_config.main([str(path)]), 0)

    def test_invalid_file_reports_paths_but_never_values(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "broken.toml"
            path.write_text(
                '[[destinations]]\ntype = "smb_nas"\npassword = "super-secret"\n',
                encoding="utf-8",
            )
            output = io.StringIO()
            with contextlib.redirect_stdout(output):
                code = validate_config.main([str(path)])
        self.assertEqual(code, 1)
        self.assertIn("/destinations/0", output.getvalue())
        self.assertNotIn("super-secret", output.getvalue())

    def test_unparseable_file_fails_without_printing_content(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "broken.toml"
            path.write_text('secret = "hunter2"\nnope', encoding="utf-8")
            output = io.StringIO()
            with contextlib.redirect_stdout(output):
                code = validate_config.main([str(path)])
        self.assertEqual(code, 1)
        self.assertNotIn("hunter2", output.getvalue())


if __name__ == "__main__":
    unittest.main()
