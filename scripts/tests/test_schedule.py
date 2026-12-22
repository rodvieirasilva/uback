"""Unit tests for schedule jobs (config_defines.schedule)."""

from __future__ import annotations

import json
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import parse_config  # noqa: E402
from config_defines.schedule import build_schedule_jobs  # noqa: E402
from tests.support import TempRepoCase  # noqa: E402


class ScheduleTest(TempRepoCase):
    def test_build_defines_emits_selections_and_job_references(self) -> None:
        config_path = self.root / "config.toml"
        config_path.write_text(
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
        defines = parse_config.build_defines(self.root, parse_config.load_config(config_path))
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

    def test_job_values_are_clamped_and_defaulted(self) -> None:
        jobs = build_schedule_jobs(
            {"jobs": [{"hour": 99, "minute": -1, "days": [0, 8, 3], "recent_days": -5}]}
        )[0]
        self.assertEqual(jobs["id"], "job-1")
        self.assertEqual(jobs["hour"], 23)
        self.assertEqual(jobs["minute"], 0)
        self.assertEqual(jobs["days"], [3])
        self.assertEqual(jobs["recentDays"], 0)
