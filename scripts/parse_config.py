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
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import subprocess
import sys
import tomllib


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


PROVIDER_KNOWN_KEYS = {
    "id",
    "type",
    "parent",
    "name",
    "paths",
    "destination",
    "media_types",
    "include",
    "include_hidden",
    "enabled_by_default",
    "settings",
    "export",
    "variants",
}

PROVIDER_TYPES = {
    "group",
    "media",
    "folder",
    "root",
    "whatsappdatabase",
    "whatsappdatabasedelta",
    "telegramdatabase",
    "contacts",
    "sms",
    "calllogs",
}


def _clean_list(value: object, *, lower: bool = False) -> list[str]:
    if not isinstance(value, list):
        return []
    out: list[str] = []
    for item in value:
        text = str(item).strip()
        if not text:
            continue
        out.append(text.lower() if lower else text)
    return out


def normalize_providers(raw: object) -> list[dict]:
    """Normalizes ``[[sources.providers]]`` entries into one stable shape.

    Raises ``ValueError`` on a missing id, a duplicate id, or an unknown type:
    these would silently drop or shadow a source at runtime.
    """
    providers: list[dict] = []
    seen: set[str] = set()
    for index, entry in enumerate(raw if isinstance(raw, list) else []):
        if not isinstance(entry, dict):
            continue
        provider_id = str(entry.get("id", "")).strip()
        if not provider_id:
            raise ValueError(f"sources.providers[{index}]: id is required")
        if provider_id in seen:
            raise ValueError(f"sources.providers: duplicate id '{provider_id}'")
        seen.add(provider_id)
        provider_type = str(entry.get("type", "group")).strip().lower() or "group"
        if provider_type not in PROVIDER_TYPES:
            raise ValueError(
                f"sources.providers '{provider_id}': unknown type '{provider_type}'"
            )
        paths = _clean_list(entry.get("paths"))
        if provider_type in ("media", "folder", "root") and not paths:
            raise ValueError(f"sources.providers '{provider_id}': paths are required")
        export = entry.get("export")
        export = export if isinstance(export, dict) else {}
        formatter = str(export.get("formatter", "")).strip().lower()
        template = str(export.get("template", "")).strip()
        variants = []
        for variant in entry.get("variants") if isinstance(entry.get("variants"), list) else []:
            if not isinstance(variant, dict):
                continue
            variants.append(
                {
                    "name": str(variant.get("name", "")).strip(),
                    "engine": str(variant.get("engine", "")).strip().lower(),
                    "formatter": str(variant.get("formatter", "")).strip().lower(),
                    "template": str(variant.get("template", "")).strip(),
                }
            )
        providers.append(
            {
                "id": provider_id,
                "type": provider_type,
                "parent": str(entry.get("parent", "")).strip(),
                "name": str(entry.get("name", "")).strip() or provider_id,
                "paths": paths,
                "destination": str(entry.get("destination", "")).strip()
                or provider_id.replace(".", "/"),
                "mediaTypes": _clean_list(entry.get("media_types"), lower=True),
                "include": _clean_list(entry.get("include")),
                "includeHidden": bool(entry.get("include_hidden", False)),
                "enabledByDefault": bool(entry.get("enabled_by_default", False)),
                "settings": str(entry.get("settings", "")).strip() or provider_type,
                "export": {
                    "formatter": formatter,
                    "template": template,
                },
                "variants": variants,
                # Anything else (`whatsapp_key`, `overrides`, future keys) is kept
                # so a provider can override its type's defaults.
                "overrides": {
                    str(key): value
                    for key, value in entry.items()
                    if key not in PROVIDER_KNOWN_KEYS
                },
            }
        )
    return providers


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


def deep_merge(base: object, override: object) -> object:
    """Recursively merge dicts; any other value (lists included) is replaced."""
    if not isinstance(base, dict) or not isinstance(override, dict):
        return override
    merged: dict[str, object] = dict(base)
    for key, value in override.items():
        merged[key] = deep_merge(merged.get(key), value)
    return merged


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


def normalize_exporters(raw: object) -> list[dict]:
    """One naming pattern: `type` everywhere (`kind` is accepted and renamed)."""
    exporters: list[dict] = []
    for entry in raw if isinstance(raw, list) else []:
        if not isinstance(entry, dict):
            continue
        normalized = dict(entry)
        legacy_kind = str(normalized.pop("kind", "")).strip().lower()
        source_type = str(normalized.get("type", "")).strip().lower() or legacy_kind
        if source_type:
            normalized["type"] = source_type
        exporters.append(normalized)
    return exporters


def source_defaults(data: dict[str, object]) -> dict[str, dict[str, object]]:
    """Per-type defaults from `[sources.defaults]`, keyed by lower-case type.

    Accepts both shapes:
      [[sources.defaults]]  type = "whatsapp"  whatsapp_key_env = "..."
      [sources.defaults.whatsapp]  whatsapp_key_env = "..."

    A provider entry can override a default for its own subtree.
    """
    sources = data.get("sources", {})
    sources = sources if isinstance(sources, dict) else {}
    raw = sources.get("defaults", [])
    entries: list[dict[str, object]] = []
    if isinstance(raw, list):
        entries = [entry for entry in raw if isinstance(entry, dict)]
    elif isinstance(raw, dict):
        entries = [
            {"type": key, **value}
            for key, value in raw.items()
            if isinstance(value, dict)
        ]
    out: dict[str, dict[str, object]] = {}
    for entry in entries:
        source_type = str(entry.get("type", "")).strip().lower()
        if not source_type:
            continue
        out[source_type] = {**out.get(source_type, {}), **entry}
    return out


def resolve_config_path(repo_root: Path, explicit: str | None) -> Path:
    raw = (explicit or os.environ.get("UBACK_CONFIG_FILE") or "config.toml").strip()
    path = Path(raw)
    return path if path.is_absolute() else repo_root / path


def _as_int(value: object, fallback: int) -> int:
    try:
        return int(value)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return fallback


def build_defines(repo_root: Path, data: dict[str, object], profile: str = "") -> dict[str, str]:
    destination = data.get("destination", {})
    destination_type = "smb_nas"
    if isinstance(destination, dict) and destination.get("type"):
        destination_type = str(destination["type"])

    smb = data.get("smb", {})
    smb = smb if isinstance(smb, dict) else {}
    destinations = []
    raw_destinations = data.get("destinations")
    if isinstance(raw_destinations, list):
        for index, entry in enumerate(raw_destinations):
            if not isinstance(entry, dict):
                continue
            name = str(entry.get("name", "")).strip() or f"Destination {index + 1}"
            destinations.append(
                {
                    "id": str(entry.get("id", "")).strip() or f"dest-{index + 1}",
                    "type": str(entry.get("type", "smb_nas")),
                    "name": name,
                    "enabled": bool(entry.get("enabled", True)),
                    "parallelEnabled": bool(entry.get("parallel_enabled", False)),
                    "host": str(entry.get("host", "")),
                    "port": _as_int(entry.get("port", 445), 445),
                    "share": str(entry.get("share", "")),
                    "basePath": str(entry.get("base_path", "")),
                    "username": str(entry.get("username", "")),
                    "password": str(entry.get("password", "")),
                    "domain": str(entry.get("domain", "")),
                }
            )
    whatsapp = data.get("whatsapp", {})
    whatsapp = whatsapp if isinstance(whatsapp, dict) else {}
    telegram = dict(data.get("telegram", {})) if isinstance(data.get("telegram"), dict) else {}
    # `[sources.defaults]` entries override the legacy top-level chat tables.
    defaults = source_defaults(data)
    whatsapp = {**whatsapp, **defaults.get("whatsapp", {})}
    telegram = {**telegram, **defaults.get("telegram", {})}
    rclone = data.get("rclone", {})
    rclone = rclone if isinstance(rclone, dict) else {}
    device = data.get("device", {})
    device = device if isinstance(device, dict) else {}
    schedule = data.get("schedule", {})
    schedule = schedule if isinstance(schedule, dict) else {}
    selections = []
    raw_selections = data.get("selections")
    if isinstance(raw_selections, dict):
        for selection_id, spec in raw_selections.items():
            spec = spec if isinstance(spec, dict) else {}
            name = str(spec.get("name", "")).strip() or str(selection_id)
            raw_sources = spec.get("sources", [])
            sources = []
            if isinstance(raw_sources, list):
                sources = [str(src).strip() for src in raw_sources if str(src).strip()]
            raw_groups = spec.get("groups", [])
            groups = []
            if isinstance(raw_groups, list):
                groups = [str(grp).strip() for grp in raw_groups if str(grp).strip()]
            entry: dict[str, object] = {
                "id": f"sel.{selection_id}",
                "name": name,
                "sourceIds": sources,
            }
            if groups:
                entry["groups"] = groups
            selections.append(entry)
    jobs = []
    raw_jobs = schedule.get("jobs")
    if isinstance(raw_jobs, list):
        for index, job in enumerate(raw_jobs):
            if not isinstance(job, dict):
                continue
            raw_days = job.get("days", [1, 2, 3, 4, 5, 6, 7])
            days = []
            if isinstance(raw_days, list):
                days = [d for d in (_as_int(x, 0) for x in raw_days) if 1 <= d <= 7]
            jobs.append(
                {
                    "id": str(job.get("id", f"job-{index + 1}")),
                    "days": days or [1, 2, 3, 4, 5, 6, 7],
                    "hour": min(23, max(0, _as_int(job.get("hour", 3), 3))),
                    "minute": min(59, max(0, _as_int(job.get("minute", 0), 0))),
                    "enabled": bool(job.get("enabled", True)),
                    "recentDays": max(0, _as_int(job.get("recent_days", 0), 0)),
                    "sourceSelection": (
                        f"sel.{str(job['selection']).strip()}"
                        if str(job.get("selection", "")).strip()
                        else ""
                    ),
                    "batchLimit": (
                        max(0, _as_int(job["batch_limit"], 0)) if "batch_limit" in job else None
                    ),
                    "maxRunMinutes": (
                        max(0, _as_int(job["max_run_minutes"], 0))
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
    sources = data.get("sources", {})
    sources = sources if isinstance(sources, dict) else {}
    groups = []
    raw_groups = sources.get("groups", {})
    if isinstance(raw_groups, dict):
        for group_id, spec in raw_groups.items():
            spec = spec if isinstance(spec, dict) else {}
            name = str(spec.get("name", "")).strip() or str(group_id)
            parent = str(spec.get("parent", "")).strip()
            groups.append({"id": str(group_id), "name": name, "parent": parent})
    exporters = normalize_exporters(sources.get("exporters"))
    providers = normalize_providers(sources.get("providers"))
    source_tree = (
        {
            "groups": groups,
            "exporters": exporters,
            **({"providers": providers} if providers else {}),
        }
        if (groups or exporters or providers)
        else {}
    )

    whatsapp_key = os.environ.get("UBACK_WHATSAPP_KEY_OVERRIDE")
    if whatsapp_key is None:
        whatsapp_key = str(whatsapp.get("whatsapp_key") or whatsapp.get("backup_key_64", ""))
    else:
        whatsapp_key = whatsapp_key.strip()

    return {
        "UBACK_PROFILE_NAME": profile.strip().lower(),
        "UBACK_DESTINATION_TYPE": destination_type,
        "UBACK_SMB_HOST": str(smb.get("host", "")),
        "UBACK_SMB_PORT": str(smb.get("port", 445)),
        "UBACK_SMB_SHARE": str(smb.get("share", "")),
        "UBACK_SMB_BASE_PATH": str(smb.get("base_path", "")),
        "UBACK_SMB_USERNAME": str(smb.get("username", "")),
        "UBACK_SMB_PASSWORD": str(smb.get("password", "")),
        "UBACK_SMB_DOMAIN": str(smb.get("domain", "")),
        "UBACK_SMB_PARALLEL": "true" if bool(smb.get("parallel_enabled", False)) else "false",
        "UBACK_DESTINATIONS": json.dumps(destinations, separators=(",", ":")) if destinations else "",
        "UBACK_WHATSAPP_KEY": whatsapp_key,
        "UBACK_RCLONE_PATH": str(rclone.get("path", "")),
        "UBACK_RCLONE_ROOT": "true" if bool(rclone.get("root", False)) else "false",
        "UBACK_RCLONE_ARGS": json.dumps(
            [str(arg) for arg in rclone.get("args", []) if str(arg).strip()]
            if isinstance(rclone.get("args"), list)
            else [],
            separators=(",", ":"),
        ),
        "UBACK_RCLONE_VERIFY": (
            str(rclone.get("verify", "files")).strip().lower()
            if str(rclone.get("verify", "files")).strip().lower() in ("files", "folder", "none")
            else "files"
        ),
        "UBACK_TELEGRAM_API_ID": str(telegram.get("api_id", "")),
        "UBACK_TELEGRAM_API_HASH": str(telegram.get("api_hash", "")),
        "UBACK_TELEGRAM_PHONE": str(telegram.get("phone_number", "")),
        "UBACK_TELEGRAM_PASSWORD": str(telegram.get("password", "")),
        "UBACK_DEVICE_FOLDER": str(device.get("folder", "")),
        "UBACK_HOME_SSID": str(schedule.get("home_ssid", "")),
        "UBACK_SCHEDULE_WIFI_ONLY": "true" if bool(schedule.get("wifi_only", True)) else "false",
        # A schedule defined in the TOML is enabled by default in the UI.
        "UBACK_SCHEDULE_ENABLED": (
            "true"
            if bool(schedule.get("enabled", bool(jobs)))
            else "false"
        ),
        "UBACK_SCHEDULE_MODE": str(schedule.get("mode", "copy")).strip().lower() or "copy",
        "UBACK_SCHEDULE_GALLERY_SYNC": "true" if bool(schedule.get("gallery_auto_sync", True)) else "false",
        "UBACK_SCHEDULE_JOBS": json.dumps(jobs, separators=(",", ":")) if jobs else "",
        "UBACK_SELECTIONS": json.dumps(selections, separators=(",", ":")) if selections else "",
        "UBACK_SOURCE_TREE": json.dumps(source_tree, separators=(",", ":")) if source_tree else "",
        "UBACK_APP_VERSION": read_pubspec_version(repo_root),
        "UBACK_BUILD_DATE": read_build_date(repo_root),
        "UBACK_GIT_SHA": read_git_sha(repo_root),
    }


def write_defines(repo_root: Path, defines: dict[str, str], out_path: Path | None = None) -> Path:
    target = out_path or (
        repo_root / "android" / "src" / "main" / "assets" / "uback-defaults.json"
    )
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
