"""Assembles the native defaults JSON from a parsed config."""

from __future__ import annotations

import json
from pathlib import Path

from .chats import chat_defines
from .destinations import (
    build_destinations,
    destination_type,
    rclone_defines,
    smb_defines,
)
from .metadata import read_build_date, read_git_sha, read_pubspec_version
from .schedule import build_schedule_jobs, schedule_defines
from .selections import build_selections
from .source_tree import build_source_tree


def build_defines(repo_root: Path, data: dict[str, object], profile: str = "") -> dict[str, str]:
    device = data.get("device", {})
    device = device if isinstance(device, dict) else {}
    schedule = data.get("schedule", {})
    schedule = schedule if isinstance(schedule, dict) else {}
    sources = data.get("sources", {})
    sources = sources if isinstance(sources, dict) else {}

    destinations = build_destinations(data)
    jobs = build_schedule_jobs(schedule)
    selections = build_selections(data)
    source_tree = build_source_tree(sources)

    return {
        "UBACK_PROFILE_NAME": profile.strip().lower(),
        "UBACK_DESTINATION_TYPE": destination_type(data),
        **smb_defines(data),
        "UBACK_DESTINATIONS": (
            json.dumps(destinations, separators=(",", ":")) if destinations else ""
        ),
        **chat_defines(data),
        **rclone_defines(data),
        "UBACK_DEVICE_FOLDER": str(device.get("folder", "")),
        **schedule_defines(schedule, jobs),
        "UBACK_SELECTIONS": (
            json.dumps(selections, separators=(",", ":")) if selections else ""
        ),
        "UBACK_SOURCE_TREE": (
            json.dumps(source_tree, separators=(",", ":")) if source_tree else ""
        ),
        "UBACK_APP_VERSION": read_pubspec_version(repo_root),
        "UBACK_BUILD_DATE": read_build_date(repo_root),
        "UBACK_GIT_SHA": read_git_sha(repo_root),
    }
