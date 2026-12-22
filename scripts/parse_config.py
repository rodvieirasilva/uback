#!/usr/bin/env python3
"""Parse local config TOML (base + optional device profile) into android/src/main/assets/uback-defaults.json.

The config file is gitignored and may contain secrets. This script NEVER prints secret
values: it only reports which sections/profile were loaded.

Usage:
  python3 scripts/parse_config.py                       # config.toml, no profile
  python3 scripts/parse_config.py --profile rodrigos23fe     # config.toml + [profiles.rodrigos23fe]
  python3 scripts/parse_config.py --config config.rodrigos23fe.local.toml
  UBACK_CONFIG_FILE=... UBACK_PROFILE=... python3 scripts/parse_config.py

A profile is deep-merged over the base config, so a per-phone file only needs to list
what differs (destination, device folder, telegram, sources, ...).
"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import sys
import tomllib

from lib import constants

# Re-exported for config_schema.py, build_device_apks.py and local helpers.
from config_defines.defines import build_defines  # noqa: F401
from config_defines.exporters import normalize_exporters  # noqa: F401
from config_defines.metadata import (  # noqa: F401
    read_build_date,
    read_git_sha,
    read_pubspec_version,
)
from config_defines.providers import PROVIDER_TYPES, normalize_providers  # noqa: F401
from config_defines.source_defaults import source_defaults  # noqa: F401


# Bump when the config format changes in a way older parsers cannot read.
SUPPORTED_SCHEMA_VERSION = 1


def validate_schema_version(data: dict[str, object]) -> None:
    """Rejects a config written for a newer UBack than this parser."""
    raw = data.get("schema_version")
    if raw is None:
        return
    try:
        version = int(raw)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        raise ValueError(f"schema_version must be an integer, got {raw!r}") from None
    if version > SUPPORTED_SCHEMA_VERSION:
        raise ValueError(
            f"config schema_version {version} is newer than this UBack supports "
            f"({SUPPORTED_SCHEMA_VERSION}); update the app"
        )


def _is_id_table(value: object) -> bool:
    return (
        isinstance(value, list)
        and bool(value)
        and all(
            isinstance(entry, dict) and isinstance(entry.get("id"), str)
            for entry in value
        )
    )


def _merge_id_lists(base: list, override: list) -> list:
    merged = list(base)
    for entry in override:
        entry_id = entry["id"]
        index = next(
            (i for i, existing in enumerate(merged) if existing.get("id") == entry_id),
            -1,
        )
        if index < 0:
            merged.append(entry)
        else:
            merged[index] = deep_merge(merged[index], entry)
    return merged


def deep_merge(base: object, override: object) -> object:
    """Recursively merges dicts and id-carrying lists of tables.

    Mirrors the on-device ``ConfigMerge.kt``: lists whose entries are all
    tables with a string ``id`` (providers, exporters) merge entry by entry by
    id; every other value, lists included, is replaced.
    """
    if isinstance(base, dict) and isinstance(override, dict):
        merged: dict[str, object] = dict(base)
        for key, value in override.items():
            merged[key] = deep_merge(merged.get(key), value)
        return merged
    if _is_id_table(base) and _is_id_table(override):
        return _merge_id_lists(base, override)
    return override


def load_config(
    config_path: Path,
    profile: str = "",
    configs_dir: Path | None = None,
) -> dict[str, object]:
    """Loads a TOML config and deep-merges `[profiles.<profile>]` over the base.

    When [configs_dir] is given, the layered layout is used instead of a single
    file: `configs_dir/base/*.toml|*.json` first, then the same for
    `configs_dir/<profile>/` (later files win). Files are merged in lexical
    order, so numeric prefixes control precedence.
    """
    profile_name = profile.strip().lower()
    if configs_dir is not None:
        data = merge_config_dir(configs_dir / "base")
        if profile_name and (configs_dir / profile_name).is_dir():
            data = deep_merge(data, merge_config_dir(configs_dir / profile_name))  # type: ignore[assignment]
    elif not config_path.exists():
        return {}
    else:
        with config_path.open("rb") as f:
            data = tomllib.load(f)
    if profile_name:
        profiles = data.get("profiles", {})
        if isinstance(profiles, dict) and isinstance(profiles.get(profile_name), dict):
            data = deep_merge(data, profiles[profile_name])  # type: ignore[arg-type]
    validate_schema_version(data)  # type: ignore[arg-type]
    # Legacy per-profile flag: `enable_telegram = false` -> `[telegram].enabled = false`
    if "enable_telegram" in data:
        telegram = data.setdefault("telegram", {})
        if isinstance(telegram, dict):
            telegram["enabled"] = bool(data["enable_telegram"])
    return data


CONFIG_FILE_SUFFIXES = (".toml", ".json")


def merge_config_dir(config_dir: Path) -> dict[str, object]:
    """Deep-merges every TOML/JSON file in [config_dir], in lexical order.

    Missing directories are empty, so a phone directory only needs the files it
    actually overrides.
    """
    if not config_dir.is_dir():
        return {}
    merged: dict[str, object] = {}
    for path in sorted(config_dir.iterdir()):
        if not path.is_file() or path.suffix.lower() not in CONFIG_FILE_SUFFIXES:
            continue
        if path.suffix.lower() == ".json":
            parsed = json.loads(path.read_text(encoding="utf-8"))
        else:
            with path.open("rb") as f:
                parsed = tomllib.load(f)
        if not isinstance(parsed, dict):
            raise ValueError(f"{path}: config root must be an object")
        merged = deep_merge(merged, parsed)  # type: ignore[assignment]
    return merged


def resolve_configs_dir(repo_root: Path, explicit: str | None) -> Path | None:
    raw = (explicit or os.environ.get("UBACK_CONFIGS_DIR", "")).strip()
    if not raw:
        return None
    path = Path(raw)
    return path if path.is_absolute() else repo_root / path


def resolve_config_path(repo_root: Path, explicit: str | None) -> Path:
    raw = (explicit or os.environ.get("UBACK_CONFIG_FILE") or "config.toml").strip()
    path = Path(raw)
    return path if path.is_absolute() else repo_root / path


def write_defines(repo_root: Path, defines: dict[str, str], out_path: Path | None = None) -> Path:
    target = out_path or (repo_root / constants.DEFAULTS_ASSET)
    target.parent.mkdir(parents=True, exist_ok=True)
    with target.open("w", encoding="utf-8") as f:
        json.dump(defines, f, indent=2, sort_keys=True)
        f.write("\n")
    os.chmod(target, 0o600)
    return target


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--config", default=None, help="Config TOML (default: $UBACK_CONFIG_FILE or config.toml)")
    parser.add_argument(
        "--configs",
        default=None,
        help="Layered config dir (base/ + <profile>/ *.toml|*.json; default: $UBACK_CONFIGS_DIR)",
    )
    parser.add_argument("--profile", default=None, help="Profile name under [profiles.<name>] (default: $UBACK_PROFILE)")
    parser.add_argument("--out", default=None, help="Output JSON (default: android/dart_defines.json)")
    args = parser.parse_args(argv)

    repo_root = Path(__file__).resolve().parent.parent
    profile = args.profile if args.profile is not None else os.environ.get("UBACK_PROFILE", "")
    config_path = resolve_config_path(repo_root, args.config)
    configs_dir = resolve_configs_dir(repo_root, args.configs)
    out_path = Path(args.out) if args.out else None

    try:
        data = load_config(config_path, profile, configs_dir=configs_dir)
    except ValueError as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    if configs_dir is not None:
        suffix = f" (profile: {profile})" if profile.strip() else ""
        print(f"Loaded layered config from {configs_dir}{suffix}")
    elif config_path.exists():
        suffix = f" (profile: {profile})" if profile.strip() else ""
        print(f"Loaded compile-time defaults from {config_path}{suffix}")
    else:
        print(
            f"Note: {config_path} not found; writing empty compile-time defaults "
            f"(copy config.example.toml -> config.toml to inject NAS defaults)."
        )

    defines = build_defines(repo_root, data, profile)
    target = write_defines(repo_root, defines, out_path)
    print(f"Wrote {target}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
