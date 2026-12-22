"""Unit tests for phone profile assembly (device_config.phone_profile)."""

from __future__ import annotations

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from device_config import device_catalog, phone_profile  # noqa: E402


class PhoneProfileTest(unittest.TestCase):
    def test_build_phone_config_has_telegram_toggle_and_all_exporters(self) -> None:
        spec = {"folder": "device-a", "telegram": False, "downloads": True}
        config = phone_profile.build_phone_config("phone", spec, {})  # type: ignore[arg-type]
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

    def test_motog8_config_backs_up_root_services_without_chat_exporters(self) -> None:
        spec = device_catalog.PHONES["rodrigomotog8power"]
        config = phone_profile.build_phone_config("rodrigomotog8power", spec, {})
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
        config = phone_profile.build_phone_config(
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
        config = phone_profile.build_phone_config(
            "phone", {"folder": "device-a", "whatsapp_app": "whatsapp"}, {}  # type: ignore[arg-type]
        )
        selections = config["selections"]  # type: ignore[index]
        self.assertEqual(selections["whatsapp"]["groups"], ["whatsapp"])
        jobs = config["schedule"]["jobs"]  # type: ignore[index]
        self.assertEqual([j["id"] for j in jobs], ["daily-whatsapp", "weekly"])
        self.assertNotIn("daily", [j["id"] for j in jobs])
