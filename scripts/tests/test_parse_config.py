"""Unit tests for parse_config.py profile merging and dart defines."""

from __future__ import annotations

import json
import os
from pathlib import Path
import sys
import tempfile
import tomllib
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import device_configs  # noqa: E402
import parse_config  # noqa: E402
import build_device_apks  # noqa: E402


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
exporters = [{ kind = "app", id = "camera.images", group = "photos", enabled = true }]

[profiles.phone_b.sources.groups.camera]
name = "Camera"

[profiles.phone_b.sources.groups.photos]
name = "Photos"
parent = "camera"
"""


class ParseConfigTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "mobile").mkdir()
        (self.root / "mobile" / "pubspec.yaml").write_text("name: uback\nversion: 1.4.2+7\n")
        self.config_path = self.root / "config.toml"
        self.config_path.write_text(BASE_TOML)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_deep_merge_keeps_base_and_replaces_lists(self) -> None:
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

    def test_load_config_without_profile_keeps_base(self) -> None:
        data = parse_config.load_config(self.config_path, "")
        self.assertEqual(data["device"]["folder"], "base-device")
        self.assertTrue(data["telegram"]["enabled"])

    def test_build_defines_emits_device_folder_and_source_tree(self) -> None:
        data = parse_config.load_config(self.config_path, "phone_b")
        defines = parse_config.build_defines(self.root, data, "phone_b")
        self.assertEqual(defines["UBACK_DEVICE_FOLDER"], "base-device")
        tree = json.loads(defines["UBACK_SOURCE_TREE"])
        self.assertEqual(
            tree["groups"],
            [
                {"id": "camera", "name": "Camera", "parent": ""},
                {"id": "photos", "name": "Photos", "parent": "camera"},
            ],
        )
        self.assertEqual(tree["exporters"][0]["id"], "camera.images")
        self.assertEqual(tree["exporters"][0]["group"], "photos")
        self.assertEqual(defines["UBACK_APP_VERSION"], "1.4.2")
        self.assertEqual(defines["UBACK_PROFILE_NAME"], "phone_b")

    def test_build_defines_emits_declared_destination_list(self) -> None:
        self.config_path.write_text(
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
        data = parse_config.load_config(self.config_path)
        defines = parse_config.build_defines(self.root, data)
        destinations = json.loads(defines["UBACK_DESTINATIONS"])
        self.assertEqual([d["name"] for d in destinations], ["NAS", "Cloud"])
        self.assertEqual(destinations[0]["port"], 445)
        self.assertEqual(destinations[0]["basePath"], "")
        self.assertFalse(destinations[1]["enabled"])
        self.assertEqual(destinations[1]["domain"], "us-east-1")

    def test_build_defines_emits_selections_and_job_references(self) -> None:
        self.config_path.write_text(
            '[selections.gallery]\n'
            'name = "Gallery"\n'
            'sources = ["camera.images", "screenshots"]\n'
            'groups = ["camera"]\n'
            '\n'
            '[schedule]\n'
            'mode = "crop"\n'
            'jobs = [\n'
            '  { id = "daily", days = [1, 2], hour = 23, minute = 30, recent_days = 2, batch_limit = 0 },\n'
            '  { id = "services", hour = 4, selection = "gallery", max_run_minutes = 0, mode = "copy", engine = "rclone", rclone_root = true, rclone_args = ["--max-age", "2d"] },\n'
            ']\n'
            '\n'
            '[rclone]\n'
            'enabled = true\n'
            'path = "/data/local/tmp/rclone"\n'
            'root = true\n'
            'verify = "folder"\n'
            'args = ["--transfers", "16"]\n'
            '\n'
            '[rootservice]\n'
            'enabled = true\n'
        )
        data = parse_config.load_config(self.config_path)
        defines = parse_config.build_defines(self.root, data)
        selections = json.loads(defines["UBACK_SELECTIONS"])
        self.assertEqual(selections[0]["id"], "sel.gallery")
        self.assertEqual(selections[0]["name"], "Gallery")
        self.assertEqual(selections[0]["sourceIds"], ["camera.images", "screenshots"])
        self.assertEqual(selections[0]["groups"], ["camera"])
        jobs = json.loads(defines["UBACK_SCHEDULE_JOBS"])
        self.assertEqual(jobs[0]["recentDays"], 2)
        self.assertEqual(jobs[0]["sourceSelection"], "")
        self.assertEqual(jobs[0]["batchLimit"], 0)
        self.assertIsNone(jobs[0]["maxRunMinutes"])
        self.assertEqual(jobs[1]["sourceSelection"], "sel.gallery")
        self.assertEqual(jobs[1]["maxRunMinutes"], 0)
        self.assertIsNone(jobs[1]["batchLimit"])
        self.assertEqual(jobs[1]["mode"], "copy")
        self.assertEqual(defines["UBACK_SCHEDULE_MODE"], "crop")
        self.assertEqual(jobs[1]["engine"], "rclone")
        self.assertEqual(jobs[1]["rcloneRoot"], True)
        self.assertEqual(jobs[1]["rcloneArgs"], ["--max-age", "2d"])
        self.assertEqual(defines["UBACK_ENABLE_RCLONE"], "true")
        self.assertEqual(defines["UBACK_RCLONE_PATH"], "/data/local/tmp/rclone")
        self.assertEqual(defines["UBACK_RCLONE_ROOT"], "true")
        self.assertEqual(json.loads(defines["UBACK_RCLONE_ARGS"]), ["--transfers", "16"])
        self.assertEqual(defines["UBACK_RCLONE_VERIFY"], "folder")
        self.assertEqual(defines["UBACK_ENABLE_ROOT_SERVICE"], "true")
        # Jobs declared in the TOML enable the schedule by default.
        self.assertEqual(defines["UBACK_SCHEDULE_ENABLED"], "true")

    def test_build_defines_has_empty_tree_and_key_by_default(self) -> None:
        data = parse_config.load_config(self.config_path, "")
        with mock.patch.dict(os.environ, {}, clear=False):
            os.environ.pop("UBACK_WHATSAPP_KEY_OVERRIDE", None)
            defines = parse_config.build_defines(self.root, data, "")
        self.assertEqual(defines["UBACK_SOURCE_TREE"], "")
        self.assertEqual(defines["UBACK_DESTINATIONS"], "")
        self.assertEqual(defines["UBACK_WHATSAPP_KEY"], "")
        self.assertEqual(defines["UBACK_SCHEDULE_WIFI_ONLY"], "true")
        self.assertEqual(defines["UBACK_SCHEDULE_GALLERY_SYNC"], "true")
        self.assertEqual(defines["UBACK_SCHEDULE_ENABLED"], "false")
        self.assertEqual(defines["UBACK_ENABLE_RCLONE"], "false")
        self.assertEqual(defines["UBACK_RCLONE_VERIFY"], "files")
        self.assertEqual(defines["UBACK_ENABLE_ROOT_SERVICE"], "false")

    def test_whatsapp_key_override_from_env_is_used_without_touching_config(self) -> None:
        data = parse_config.load_config(self.config_path, "")
        with mock.patch.dict(os.environ, {"UBACK_WHATSAPP_KEY_OVERRIDE": "  abcdef  "}):
            defines = parse_config.build_defines(self.root, data, "")
        self.assertEqual(defines["UBACK_WHATSAPP_KEY"], "abcdef")

    def test_resolve_config_path_relative_and_absolute(self) -> None:
        self.assertEqual(
            parse_config.resolve_config_path(self.root, "config.x.local.toml"),
            self.root / "config.x.local.toml",
        )
        abs_path = self.root / "elsewhere.toml"
        self.assertEqual(parse_config.resolve_config_path(self.root, str(abs_path)), abs_path)


class DeviceConfigsTest(unittest.TestCase):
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
                    {"kind": "app", "id": "camera.images", "group": "photos", "tags": ["a", "b"]},
                    {"kind": "folder", "path": "DJI/Media"},
                ],
            },
        }
        parsed = tomllib.loads(device_configs.dump_toml(data))
        self.assertEqual(parsed, data)

    def test_build_phone_config_has_telegram_toggle_and_all_exporters(self) -> None:
        spec = {"folder": "device-a", "telegram": False, "downloads": True}
        config = device_configs.build_phone_config("phone", spec, {})  # type: ignore[arg-type]
        self.assertEqual(config["device"]["folder"], "device-a")  # type: ignore[index]
        self.assertFalse(config["telegram"]["enabled"])  # type: ignore[index]
        exporters = config["sources"]["exporters"]  # type: ignore[index]
        groups = config["sources"]["groups"]  # type: ignore[index]
        kinds = [e["kind"] for e in exporters]
        self.assertIn("whatsapp", kinds)
        self.assertNotIn("telegram", kinds)
        self.assertIn("downloads.media", [e.get("id") for e in exporters])
        self.assertEqual(groups["camera"]["name"], "Camera")
        self.assertIn("downloads", groups)
        self.assertNotIn("smb", config)
        self.assertNotIn("destination", config)
        self.assertTrue(config["destinations"][0]["enabled"])  # type: ignore[index]
        for exporter in exporters:
            group = exporter.get("group", "")
            if group:
                self.assertIn(group, groups)

    def test_used_groups_keeps_referenced_groups_and_ancestors(self) -> None:
        exporters = [{"group": "photos"}, {"group": "camera"}]
        groups = {
            "media": {"name": "Media"},
            "photos": {"name": "Photos", "parent": "media"},
            "camera": {"name": "Camera", "parent": "photos"},
            "unused": {"name": "Unused"},
        }
        with mock.patch.dict(device_configs.GROUPS, groups, clear=True):
            used = device_configs._used_groups(exporters)
        self.assertEqual(set(used), {"media", "photos", "camera"})

    def test_motog8_config_backs_up_root_services_without_chat_exporters(self) -> None:
        spec = device_configs.PHONES["rodrigomotog8power"]
        config = device_configs.build_phone_config("rodrigomotog8power", spec, {})
        exporters = config["sources"]["exporters"]  # type: ignore[index]
        groups = config["sources"]["groups"]  # type: ignore[index]

        kinds = [e["kind"] for e in exporters]
        self.assertNotIn("whatsapp", kinds)
        self.assertNotIn("telegram", kinds)
        self.assertIn("camera.images", [e.get("id") for e in exporters])

        root_exporters = [e for e in exporters if e.get("root") is True]
        self.assertTrue(root_exporters)
        self.assertTrue(
            all(
                e.get("include_hidden") is True
                for e in root_exporters
                if e.get("snapshot") is not False
            )
        )
        maildir = next(e for e in root_exporters if str(e["path"]).endswith("Maildir"))
        self.assertIs(maildir.get("snapshot"), False)
        self.assertIs(maildir.get("include_hidden"), False)
        # The incremental window backs up only the stable-mirror sources.
        self.assertEqual(maildir.get("id"), "custom.maildir")
        selections = config["selections"]  # type: ignore[index]
        self.assertEqual(selections["incremental"]["sources"], ["custom.maildir"])
        jobs = config["schedule"]["jobs"]  # type: ignore[index]
        incremental_job = next(j for j in jobs if j["id"] == "incremental")
        self.assertEqual(incremental_job["selection"], "incremental")
        self.assertEqual(incremental_job.get("batch_limit"), 0)
        self.assertEqual(incremental_job.get("max_run_minutes"), 0)
        # Mail configs & state keep the timestamped snapshot layout (pruned to the last 5).
        for suffix in ("mailbackup/state", "mailbackup/accounts.json", "mailbackup/.mbsyncrc"):
            entry = next(e for e in root_exporters if str(e["path"]).endswith(suffix))
            self.assertIsNot(entry.get("snapshot"), False)
        self.assertIn("/data/adb/adguardhome/data", [e["path"] for e in root_exporters])
        self.assertIn("/data/adb/waxum", [e["path"] for e in root_exporters])
        self.assertIn("/data/adb/service.d", [e["path"] for e in root_exporters])

        self.assertEqual(groups["services_adguard"]["parent"], "services")
        self.assertEqual(groups["services_waxum"]["parent"], "services")
        for exporter in exporters:
            group = exporter.get("group", "")
            if group:
                self.assertIn(group, groups)

    def test_build_phone_config_includes_telegram_when_enabled(self) -> None:
        config = device_configs.build_phone_config(
            "phone", {"folder": "device-a", "telegram": True}, {}  # type: ignore[arg-type]
        )
        kinds = [e["kind"] for e in config["sources"]["exporters"]]  # type: ignore[index]
        self.assertIn("telegram", kinds)
        self.assertTrue(config["telegram"]["enabled"])  # type: ignore[index]
        selections = config["selections"]  # type: ignore[index]
        self.assertEqual(selections["telegram"]["groups"], ["telegram"])
        jobs = config["schedule"]["jobs"]  # type: ignore[index]
        daily = next(j for j in jobs if j["id"] == "daily-telegram")
        self.assertEqual(daily["selection"], "telegram")
        self.assertEqual(daily["recent_days"], 2)
        self.assertEqual(next(j for j in jobs if j["id"] == "weekly")["selection"], "everything")

    def test_build_phone_config_whatsapp_daily_window(self) -> None:
        config = device_configs.build_phone_config(
            "phone", {"folder": "device-a", "whatsapp_app": "whatsapp"}, {}  # type: ignore[arg-type]
        )
        selections = config["selections"]  # type: ignore[index]
        self.assertEqual(selections["whatsapp"]["groups"], ["whatsapp"])
        jobs = config["schedule"]["jobs"]  # type: ignore[index]
        self.assertEqual([j["id"] for j in jobs], ["daily-whatsapp", "weekly"])
        self.assertNotIn("daily", [j["id"] for j in jobs])


class BuildDeviceApksTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_discover_phone_configs_finds_only_phone_profiles(self) -> None:
        for name in (
            "config.rodrigo.local.toml",
            "config.jaqueline.local.toml",
            "config.toml",
            "config.example.toml",
            "config.notes.txt",
        ):
            (self.root / name).write_text("")
        self.assertEqual(
            sorted(build_device_apks.discover_phone_configs(self.root)),
            ["jaqueline", "rodrigo"],
        )

    def test_resolve_whatsapp_key_prefers_explicit_env_then_folder(self) -> None:
        config = self.root / "config.phone.local.toml"
        config.write_text('[device]\nfolder = "phone-folder"\n')
        key_envs = {
            "WHATSAPP_64DIGI_phone-folder": "from-folder",
            "WHATSAPP_64DIGI_phone": "from-phone",
        }
        self.assertEqual(
            build_device_apks.resolve_whatsapp_key("phone", config, key_envs),
            ("from-folder", "WHATSAPP_64DIGI_phone-folder"),
        )

        config.write_text('[device]\nfolder = "phone-folder"\nwhatsapp_key_env = "WHATSAPP_64DIGI_phone"\n')
        self.assertEqual(
            build_device_apks.resolve_whatsapp_key("phone", config, key_envs),
            ("from-phone", "WHATSAPP_64DIGI_phone"),
        )

    def test_resolve_whatsapp_key_returns_none_when_no_key_configured(self) -> None:
        config = self.root / "config.phone.local.toml"
        config.write_text('[device]\nfolder = "phone-folder"\n')
        self.assertEqual(build_device_apks.resolve_whatsapp_key("phone", config, {}), (None, ""))

    def test_load_whatsapp_key_envs_reads_credentials_file(self) -> None:
        creds = self.root / ".credentials"
        creds.write_text(
            "# comment\nexport WHATSAPP_64DIGI_phone_a=aaa\n"
            "WHATSAPP_64DIGI_phone_b = \"bbb\"\nOTHER_SECRET=ccc\n"
        )
        with mock.patch.dict(os.environ, {}, clear=True):
            found = build_device_apks.load_whatsapp_key_envs(creds)
        self.assertEqual(found, {"WHATSAPP_64DIGI_phone_a": "aaa", "WHATSAPP_64DIGI_phone_b": "bbb"})


if __name__ == "__main__":
    unittest.main()
