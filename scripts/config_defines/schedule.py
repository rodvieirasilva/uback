"""Schedule jobs and their defines."""

from __future__ import annotations

import json

from .values import as_int


def build_schedule_jobs(schedule: dict[str, object]) -> list[dict[str, object]]:
    jobs: list[dict[str, object]] = []
    raw_jobs = schedule.get("jobs")
    if isinstance(raw_jobs, list):
        for index, job in enumerate(raw_jobs):
            if not isinstance(job, dict):
                continue
            raw_days = job.get("days", [1, 2, 3, 4, 5, 6, 7])
            days = []
            if isinstance(raw_days, list):
                days = [d for d in (as_int(x, 0) for x in raw_days) if 1 <= d <= 7]
            jobs.append(
                {
                    "id": str(job.get("id", f"job-{index + 1}")),
                    "days": days or [1, 2, 3, 4, 5, 6, 7],
                    "hour": min(23, max(0, as_int(job.get("hour", 3), 3))),
                    "minute": min(59, max(0, as_int(job.get("minute", 0), 0))),
                    "enabled": bool(job.get("enabled", True)),
                    "recentDays": max(0, as_int(job.get("recent_days", 0), 0)),
                    "sourceSelection": (
                        f"sel.{str(job['selection']).strip()}"
                        if str(job.get("selection", "")).strip()
                        else ""
                    ),
                    "batchLimit": (
                        max(0, as_int(job["batch_limit"], 0)) if "batch_limit" in job else None
                    ),
                    "maxRunMinutes": (
                        max(0, as_int(job["max_run_minutes"], 0))
                        if "max_run_minutes" in job
                        else None
                    ),
                    "mode": (
                        str(job["mode"]).strip().lower()
                        if str(job.get("mode", "")).strip().lower() in ("copy", "crop")
                        else None
                    ),
                    "engine": (
                        str(job["engine"]).strip().lower()
                        if str(job.get("engine", "")).strip().lower() in ("smb", "rclone", "rootservice")
                        else None
                    ),
                    "rcloneRoot": job.get("rclone_root")
                    if isinstance(job.get("rclone_root"), bool)
                    else None,
                    "rcloneArgs": [
                        str(arg) for arg in job["rclone_args"] if str(arg).strip()
                    ]
                    if isinstance(job.get("rclone_args"), list)
                    else None,
                    "rcloneVerify": (
                        str(job["rclone_verify"]).strip().lower()
                        if str(job.get("rclone_verify", "")).strip().lower()
                        in ("files", "folder", "none")
                        else None
                    ),
                }
            )
    return jobs


def schedule_defines(schedule: dict[str, object], jobs: list[dict[str, object]]) -> dict[str, str]:
    return {
        "UBACK_HOME_SSID": str(schedule.get("home_ssid", "")),
        "UBACK_SCHEDULE_WIFI_ONLY": "true" if bool(schedule.get("wifi_only", True)) else "false",
        # A schedule defined in the TOML is enabled by default in the UI.
        "UBACK_SCHEDULE_ENABLED": (
            "true" if bool(schedule.get("enabled", bool(jobs))) else "false"
        ),
        "UBACK_SCHEDULE_MODE": str(schedule.get("mode", "copy")).strip().lower() or "copy",
        "UBACK_SCHEDULE_GALLERY_SYNC": "true"
        if bool(schedule.get("gallery_auto_sync", True))
        else "false",
        "UBACK_SCHEDULE_JOBS": json.dumps(jobs, separators=(",", ":")) if jobs else "",
    }
