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
exporters = [{ type = "app", id = "camera.images", group = "photos", enabled = true }]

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
        (self.root / "android").mkdir()
        (self.root / "android" / "pubspec.yaml").write_text("name: uback\nversion: 1.4.2+7\n")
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

    def test_schema_version_is_validated(self) -> None:
        self.config_path.write_text('schema_version = 1\n[device]\nfolder = "p"\n')
        self.assertEqual(parse_config.load_config(self.config_path)["device"]["folder"], "p")

        self.config_path.write_text('schema_version = 2\n')
        with self.assertRaises(ValueError):
            parse_config.load_config(self.config_path)

        self.config_path.write_text('schema_version = "x"\n')
        with self.assertRaises(ValueError):
            parse_config.load_config(self.config_path)

    def test_cli_rejects_a_newer_schema(self) -> None:
        self.config_path.write_text('schema_version = 99\n')
        out = self.root / "out.json"
        self.assertEqual(
            parse_config.main(["--config", str(self.config_path), "--out", str(out)]),
            1,
        )
        self.assertFalse(out.exists())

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
        self.assertEqual(defines["UBACK_RCLONE_PATH"], "/data/local/tmp/rclone")
        self.assertEqual(defines["UBACK_RCLONE_ROOT"], "true")
        self.assertEqual(json.loads(defines["UBACK_RCLONE_ARGS"]), ["--transfers", "16"])
        self.assertEqual(defines["UBACK_RCLONE_VERIFY"], "folder")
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
        self.assertEqual(defines["UBACK_RCLONE_VERIFY"], "files")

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
                    {"type": "app", "id": "camera.images", "group": "photos", "tags": ["a", "b"]},
                    {"type": "folder", "path": "DJI/Media"},
                ],
            },
        }
        parsed = tomllib.loads(device_configs.dump_toml(data))
        self.assertEqual(parsed, data)

    def test_build_phone_config_has_telegram_toggle_and_all_exporters(self) -> None:
        spec = {"folder": "device-a", "telegram": False, "downloads": True}
        config = device_configs.build_phone_config("phone", spec, {})  # type: ignore[arg-type]
        self.assertEqual(config["device"]["folder"], "device-a")  # type: ignore[index]
        defaults = {e["type"]: e for e in config["sources"]["defaults"]}  # type: ignore[index]
        self.assertFalse(defaults["telegram"]["enabled"])
        exporters = config["sources"]["exporters"]  # type: ignore[index]
        groups = config["sources"]["groups"]  # type: ignore[index]
        kinds = [e["type"] for e in exporters]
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

        kinds = [e["type"] for e in exporters]
        self.assertNotIn("whatsapp", kinds)
        self.assertNotIn("telegram", kinds)
        self.assertIn("camera.images", [e.get("id") for e in exporters])
        # The home-lab server has no WhatsApp: no section, no key env, no group.
        self.assertNotIn("whatsapp", config)
        defaults = {e["type"]: e for e in config["sources"]["defaults"]}  # type: ignore[index]
        self.assertNotIn("whatsapp", defaults)
        self.assertNotIn("whatsapp_key_env", config["device"])  # type: ignore[index]
        everything = config["selections"]["everything"]["groups"]  # type: ignore[index]
        for group in ("whatsapp", "whatsapp_business", "telegram"):
            self.assertNotIn(group, everything)
        self.assertIn("services", everything)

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
        kinds = [e["type"] for e in config["sources"]["exporters"]]  # type: ignore[index]
        self.assertIn("telegram", kinds)
        defaults = {e["type"]: e for e in config["sources"]["defaults"]}  # type: ignore[index]
        self.assertTrue(defaults["telegram"]["enabled"])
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
        key_envs = {
            "WHATSAPP_64DIGI_phone-folder": "from-folder",
            "WHATSAPP_64DIGI_phone": "from-phone",
        }
        config = {"device": {"folder": "phone-folder"}}
        self.assertEqual(
            build_device_apks.resolve_whatsapp_key("phone", config, key_envs),
            ("from-folder", "WHATSAPP_64DIGI_phone-folder"),
        )

        config = {
            "device": {
                "folder": "phone-folder",
                "whatsapp_key_env": "WHATSAPP_64DIGI_phone",
            }
        }
        self.assertEqual(
            build_device_apks.resolve_whatsapp_key("phone", config, key_envs),
            ("from-phone", "WHATSAPP_64DIGI_phone"),
        )

    def test_resolve_whatsapp_key_returns_none_when_no_key_configured(self) -> None:
        config = {"device": {"folder": "phone-folder"}}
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


class ProvidersTest(unittest.TestCase):
    """[[sources.providers]] normalization (docs/SOURCES.md)."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "android").mkdir()
        (self.root / "android" / "pubspec.yaml").write_text("name: uback\nversion: 1.4.2+7\n")

    def tearDown(self) -> None:
        self.tmp.cleanup()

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


class LayeredConfigTest(unittest.TestCase):
    """configs/base + configs/<phone> merging (docs/SOURCES.md)."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.configs = self.root / "configs"
        (self.configs / "base").mkdir(parents=True)
        (self.configs / "phone").mkdir()
        (self.configs / "base" / "00-device.toml").write_text('[device]\nfolder = "shared"\n')
        (self.configs / "base" / "10-services.toml").write_text(
            '[telegram]\nenabled = true\napi_id = "1"\n'
        )
        (self.configs / "phone" / "00-device.toml").write_text('[device]\nfolder = "phone"\n')
        (self.configs / "phone" / "20-telegram.json").write_text(
            json.dumps({"telegram": {"api_id": "2"}})
        )

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_merge_config_dir_reads_toml_and_json_in_order(self) -> None:
        merged = parse_config.merge_config_dir(self.configs / "base")
        self.assertEqual(merged["device"]["folder"], "shared")
        self.assertEqual(merged["telegram"]["api_id"], "1")

    def test_merge_config_dir_is_empty_for_missing_dir(self) -> None:
        self.assertEqual(parse_config.merge_config_dir(self.configs / "missing"), {})

    def test_load_config_merges_base_then_profile(self) -> None:
        data = parse_config.load_config(Path(), "phone", configs_dir=self.configs)
        self.assertEqual(data["device"]["folder"], "phone")
        self.assertEqual(data["telegram"]["api_id"], "2")
        self.assertTrue(data["telegram"]["enabled"])

    def test_load_config_without_profile_keeps_base(self) -> None:
        data = parse_config.load_config(Path(), "", configs_dir=self.configs)
        self.assertEqual(data["device"]["folder"], "shared")

    def test_build_defines_from_layered_dir(self) -> None:
        repo = self.root
        (repo / "android").mkdir()
        (repo / "android" / "pubspec.yaml").write_text("name: uback\nversion: 1.4.2+7\n")
        defines = parse_config.build_defines(
            repo,
            parse_config.load_config(Path(), "phone", configs_dir=self.configs),
            "phone",
        )
        self.assertEqual(defines["UBACK_DEVICE_FOLDER"], "phone")
        self.assertEqual(defines["UBACK_TELEGRAM_API_ID"], "2")


class DeviceConfigLayoutTest(unittest.TestCase):
    """Splitting a phone config into configs/base + configs/<phone> files."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_split_sections_groups_concerns_and_drops_profiles(self) -> None:
        sections = device_configs.split_sections(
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
        self.assertEqual(set(sections[device_configs.MISC_FILE]), {"backup"})

    def test_config_diff_keeps_only_changes(self) -> None:
        base = {"device": {"folder": "a"}, "telegram": {"enabled": True, "api_id": "1"}, "list": [1]}
        override = {
            "device": {"folder": "b"},
            "telegram": {"enabled": True, "api_id": "2"},
            "list": [1],
            "new": True,
        }
        self.assertEqual(
            device_configs.config_diff(base, override),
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
        written = device_configs.write_config_tree(self.root / "configs", base, "phone", phone)
        self.assertTrue(written)
        for path in written:
            self.assertEqual(path.stat().st_mode & 0o777, 0o600)

        merged = parse_config.load_config(Path(), "phone", configs_dir=self.root / "configs")
        self.assertEqual(merged["device"]["folder"], "phone")
        self.assertFalse(merged["telegram"]["enabled"])
        self.assertNotIn("smb", merged)
        self.assertEqual(merged["schedule"]["jobs"], [{"id": "daily"}])
        self.assertEqual(merged["sources"]["providers"], [{"id": "camera.images", "type": "media"}])


    def test_discover_phone_dirs_ignores_base(self) -> None:
        root = self.root / "configs"
        (root / "base").mkdir(parents=True)
        (root / "phone-a").mkdir()
        (root / "phone-b").mkdir()
        self.assertEqual(
            set(build_device_apks.discover_phone_dirs(root)),
            {"phone-a", "phone-b"},
        )
        self.assertEqual(build_device_apks.discover_phone_dirs(self.root / "missing"), {})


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


class SourceDefaultsTest(unittest.TestCase):
    """[sources.defaults] carries per-type settings (whatsapp key, telegram)."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_defaults_by_type_from_list_form(self) -> None:
        defaults = parse_config.source_defaults(
            {
                "sources": {
                    "defaults": [
                        {"type": "WhatsApp", "whatsapp_key_env": "WHATSAPP_64DIGI_x"},
                        {"type": "telegram", "api_id": "1"},
                        {"type": "whatsapp", "whatsapp_key": "abc"},
                    ]
                }
            }
        )
        self.assertEqual(defaults["whatsapp"]["whatsapp_key_env"], "WHATSAPP_64DIGI_x")
        self.assertEqual(defaults["whatsapp"]["whatsapp_key"], "abc")
        self.assertEqual(defaults["telegram"]["api_id"], "1")

    def test_defaults_by_type_from_table_form(self) -> None:
        defaults = parse_config.source_defaults(
            {"sources": {"defaults": {"whatsapp": {"whatsapp_key_env": "Y"}}}}
        )
        self.assertEqual(defaults["whatsapp"]["whatsapp_key_env"], "Y")

    def test_defaults_override_legacy_chat_tables_in_defines(self) -> None:
        defines = parse_config.build_defines(
            self.root,
            {
                "whatsapp": {"backup_key_64": "legacy"},
                "telegram": {"enabled": True, "api_id": "old"},
                "sources": {
                    "defaults": [
                        {"type": "whatsapp", "whatsapp_key": "new"},
                        {"type": "telegram", "enabled": False, "api_id": "new"},
                    ]
                },
            },
        )
        self.assertEqual(defines["UBACK_WHATSAPP_KEY"], "new")
        self.assertEqual(defines["UBACK_TELEGRAM_API_ID"], "new")


if __name__ == "__main__":
    unittest.main()
