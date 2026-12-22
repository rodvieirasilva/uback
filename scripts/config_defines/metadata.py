"""Build metadata read from the repository (version, git sha, build date)."""

from __future__ import annotations

from datetime import datetime, timezone
from pathlib import Path
import subprocess


def read_pubspec_version(repo_root: Path) -> str:
    # Native app: the version lives in gradle.properties (UBACK_VERSION).
    gradle_properties = repo_root / "android" / "gradle.properties"
    if gradle_properties.exists():
        for line in gradle_properties.read_text(encoding="utf-8").splitlines():
            if line.strip().startswith("UBACK_VERSION="):
                return line.split("=", 1)[1].strip()
    pubspec = repo_root / "android" / "pubspec.yaml"
    if not pubspec.exists():
        return "1.0.0"
    for line in pubspec.read_text(encoding="utf-8").splitlines():
        if line.startswith("version:"):
            return line.split(":", 1)[1].strip().split("+", 1)[0]
    return "1.0.0"


def read_git_sha(repo_root: Path) -> str:
    try:
        out = subprocess.check_output(
            ["git", "rev-parse", "--short", "HEAD"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            text=True,
        ).strip()
        return out
    except Exception:
        return ""


def read_build_date(repo_root: Path) -> str:
    try:
        out = subprocess.check_output(
            ["git", "log", "-1", "--format=%cI"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            text=True,
        ).strip()
        if out:
            dt = datetime.fromisoformat(out).astimezone(timezone.utc)
            return dt.strftime("%Y-%m-%d %H:%M UTC")
    except Exception:
        pass
    return datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
