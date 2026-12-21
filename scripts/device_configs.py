#!/usr/bin/env python3
"""Generate gitignored per-phone build profiles: `config.<phone>.local.toml` (0600).

Every profile is a standalone config for `scripts/build_device_apks.py`:
base values are taken from `config.toml` when present (or auto-discovered from
~/.credentials / ~/NAS), then phone-specific overrides are applied.

NEVER prints secrets. Output files are gitignored (`*.local.toml`).

Usage: python3 scripts/device_configs.py [phone ...]
"""

from __future__ import annotations

import json
import os
from pathlib import Path
import sys

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))
import parse_config  # noqa: E402


def _bare_key(key: str) -> bool:
    return bool(key) and all(c.isalnum() or c in "-_" for c in key)


def _fmt_key(key: str) -> str:
    return key if _bare_key(key) else json.dumps(key)


def _fmt_value(value: object) -> str:
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (int, float)):
        return str(value)
    if isinstance(value, list):
        return "[" + ", ".join(_fmt_value(v) for v in value) + "]"
    return json.dumps(str(value))


def dump_toml(data: dict[str, object], prefix: list[str] | None = None) -> str:
    """Minimal TOML writer: scalars, tables and arrays of tables."""
    prefix = prefix or []
    lines: list[str] = []
    scalars = {k: v for k, v in data.items() if not isinstance(v, dict) and not (isinstance(v, list) and v and isinstance(v[0], dict))}
    tables = {k: v for k, v in data.items() if isinstance(v, dict)}
    arrays = {
        k: v
        for k, v in data.items()
        if isinstance(v, list) and v and isinstance(v[0], dict)
    }
    if prefix and (scalars or tables or arrays):
        lines.append(f"[{'.'.join(_fmt_key(p) for p in prefix)}]")
    for key, value in scalars.items():
        lines.append(f"{_fmt_key(key)} = {_fmt_value(value)}")
    for key, table in tables.items():
        block = dump_toml(table, prefix + [key])  # type: ignore[arg-type]
        if block:
            lines.append("")
            lines.append(block)
    for key, entries in arrays.items():
        for entry in entries:  # type: ignore[union-attr]
            lines.append("")
            lines.append(f"[[{'.'.join(_fmt_key(p) for p in prefix + [key])}]]")
            lines.append(dump_toml(entry, None).strip())  # type: ignore[arg-type]
    return "\n".join(line for line in lines if line is not None).strip("\n")


def _app(group: str, source_id: str, name: str, subtitle: str, folder: str) -> dict[str, object]:
    return {
        "group": group,
        "type": "app",
        "id": source_id,
        "name": name,
        "subtitle": subtitle,
        "folder": folder,
        "enabled": True,
    }


# Groups are declared once; exporters only reference their id. Add `parent` to
# nest a group under another one (e.g. "photos": {"name": "Photos", "parent": "media"}).
GROUPS: dict[str, dict[str, str]] = {
    "camera": {"name": "Camera"},
    "screens": {"name": "Screens"},
    "media": {"name": "Media"},
    "editors": {"name": "Editors"},
    "snapshots": {"name": "Snapshots"},
    "downloads": {"name": "Downloads"},
}


def _used_groups(
    exporters: list[dict[str, object]],
    groups: dict[str, dict[str, str]] = GROUPS,
) -> dict[str, dict[str, str]]:
    """Keeps only groups referenced by an exporter (and their ancestors)."""
    required: set[str] = set()
    for exporter in exporters:
        group = str(exporter.get("group", "")).strip()
        while group and group in groups and group not in required:
            required.add(group)
            group = groups[group].get("parent", "")
    return {key: dict(spec) for key, spec in groups.items() if key in required}


def _common_app_exporters(include_downloads: bool) -> list[dict[str, object]]:
    items: list[dict[str, object]] = [
        _app("camera", "camera.images", "Images", "Camera photos", "camera"),
        _app("camera", "camera.videos", "Videos", "Camera videos", "camera"),
        _app("camera", "camera.raw", "Expert RAW", "DCIM/Expert RAW (.dng)", "camera/raw"),
        _app("screens", "screenshots", "Screenshots", "DCIM & Pictures/Screenshots", "screenshots"),
        _app("screens", "screen_recordings", "Screen Recordings", "Screen recording videos", "screen-recordings"),
        _app("media", "recordings", "Recorded Audios", "Voice Recorder & Recordings", "recordings"),
        _app("media", "documents", "Documents", "Internal /Documents folder", "documents"),
        _app("editors", "editors.lightroom", "Lightroom", "Pictures/Lightroom", "editors/lightroom"),
        _app("editors", "editors.snapseed", "Snapseed", "Pictures/Snapseed", "editors/snapseed"),
        _app("editors", "editors.instagram", "Instagram", "Pictures & Movies/Instagram", "editors/instagram"),
        _app("editors", "editors.other", "Restored & Canva", "DCIM/Restored, Canva, Pinterest", "editors/other"),
        _app("snapshots", "snapshots.contacts", "Contacts (.vcf)", "Read-only contacts export", "snapshots/contacts"),
        _app("snapshots", "snapshots.sms", "SMS (.json)", "Read-only SMS export", "snapshots/sms"),
        _app("snapshots", "snapshots.call_logs", "Call Logs (.json)", "Read-only call history export", "snapshots/call-logs"),
    ]
    if include_downloads:
        items += [
            _app("downloads", "downloads.media", "Images & Videos", "Downloaded photos & videos", "downloads/media"),
            _app("downloads", "downloads.documents", "Documents & PDFs", "PDF, Office, CSV, Markdown", "downloads/documents"),
            _app("downloads", "downloads.other", "Other Files", "Archives, APKs & other downloads", "downloads/other"),
        ]
    return items


def _root_folder(
    group: str,
    path: str,
    folder: str,
    name: str,
    subtitle: str = "",
    kind: str = "folder",
    snapshot: bool = True,
    include_hidden: bool = True,
    id: str = "",
) -> dict[str, object]:
    """A root-only source (e.g. /data/adb service data) staged through `su` at backup."""
    entry: dict[str, object] = {
        "group": group,
        "type": kind,
        "path": path,
        "folder": folder,
        "name": name,
        "root": True,
        "include_hidden": include_hidden,
        "enabled": True,
    }
    if id:
        entry["id"] = id
    if not snapshot:
        entry["snapshot"] = False
    if subtitle:
        entry["subtitle"] = subtitle
    return entry


# Moto G8 Power runs as a home-lab server: no WhatsApp/Telegram, service data under
# /data/adb plus Termux. Groups nest (Services > AdGuard Home, ...).
MOTOG8_GROUPS: dict[str, dict[str, str]] = {
    "services": {"name": "Services"},
    "services_adguard": {"name": "AdGuard Home", "parent": "services"},
    "services_caddy": {"name": "Caddy", "parent": "services"},
    "services_waxum": {"name": "waxum", "parent": "services"},
    "services_tailscale": {"name": "Tailscale", "parent": "services"},
    "services_sshd": {"name": "SSH", "parent": "services"},
    "services_glance": {"name": "Glance", "parent": "services"},
    "services_boot": {"name": "Boot & modules", "parent": "services"},
    "services_mail": {"name": "Mail backup", "parent": "services"},
    "services_telegram_mcp": {"name": "Telegram MCP", "parent": "services"},
    "services_dagu": {"name": "Dagu", "parent": "services"},
    "services_process_compose": {"name": "Process Compose", "parent": "services"},
    "services_vaultwarden": {"name": "Vaultwarden", "parent": "services"},
    "services_ai_memory": {"name": "ai-memory", "parent": "services"},
    "services_picoclaw": {"name": "PicoClaw", "parent": "services"},
    "services_hermes": {"name": "Hermes", "parent": "services"},
}

MOTOG8_FOLDERS: list[dict[str, object]] = [
    _root_folder("services_adguard", "/data/adb/adguardhome/data", "services/adguardhome/data", "Data"),
    _root_folder("services_adguard", "/data/adb/adguardhome/tls", "services/adguardhome/tls", "TLS"),
    _root_folder("services_adguard", "/data/adb/adguardhome/AdGuardHome.yaml", "services/adguardhome", "Config", kind="file"),
    _root_folder("services_caddy", "/data/adb/caddy/data", "services/caddy/data", "Data"),
    _root_folder("services_caddy", "/data/adb/caddy/config", "services/caddy/config", "Config"),
    _root_folder("services_caddy", "/data/adb/caddy/Caddyfile", "services/caddy", "Caddyfile", kind="file"),
    _root_folder("services_caddy", "/data/adb/caddy/certs", "services/caddy/certs", "TLS certs"),
    _root_folder("services_waxum", "/data/adb/waxum", "services/waxum", "Sessions, DB & config"),
    # Vaultwarden password vault: the SQLite DB/attachments and the admin
    # token. The binary and web-vault are rebuildable (artifacts/ + build).
    _root_folder("services_vaultwarden", "/data/adb/vaultwarden/data", "services/vaultwarden/data", "Database & attachments"),
    _root_folder("services_vaultwarden", "/data/adb/vaultwarden/.env", "services/vaultwarden", "Config & admin token", kind="file"),
    # ai-memory: knowledge base, embedding DB and config. The embedding
    # models (~90 MB) are re-downloadable, so they are left out.
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/db", "services/ai-memory/db", "Database"),
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/wiki", "services/ai-memory/wiki", "Wiki pages"),
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/raw", "services/ai-memory/raw", "Raw observations"),
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/config.toml", "services/ai-memory", "Config", kind="file"),
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/subq.key", "services/ai-memory", "LLM key", kind="file"),
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/auth-tokens", "services/ai-memory/auth-tokens", "Auth tokens"),
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/auth-token", "services/ai-memory", "Auth token", kind="file"),
    _root_folder("services_ai_memory", "/data/adb/ai-memory/data/auth-header", "services/ai-memory", "Auth header", kind="file"),
    # PicoClaw: config, workspace and launcher auth DB (binary is rebuildable).
    _root_folder("services_picoclaw", "/data/adb/picoclaw/.picoclaw", "services/picoclaw", "Config & workspace"),
    # Hermes: agent state only - caches and logs are rebuildable.
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/sessions", "services/hermes/sessions", "Sessions"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/memories", "services/hermes/memories", "Memories"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/skills", "services/hermes/skills", "Skills"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/cron", "services/hermes/cron", "Cron"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/SOUL.md", "services/hermes", "SOUL", kind="file"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/state.db", "services/hermes", "State DB", kind="file"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/projects.db", "services/hermes", "Projects DB", kind="file"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/shared-state.db", "services/hermes", "Shared state DB", kind="file"),
    _root_folder("services_hermes", "/data/adb/hermes/.hermes/kanban.db", "services/hermes", "Kanban DB", kind="file"),
    # Web UI run history/config.
    _root_folder("services_process_compose", "/data/adb/process-compose-webui/config.yaml", "services/process-compose/webui", "Web UI config", kind="file"),
    _root_folder("services_tailscale", "/data/adb/tailscale/profile-data", "services/tailscale/profile-data", "Profile data"),
    _root_folder("services_tailscale", "/data/adb/tailscale/ssh", "services/tailscale/ssh", "SSH"),
    _root_folder("services_tailscale", "/data/adb/tailscale/tailscaled.state", "services/tailscale", "State", kind="file"),
    _root_folder("services_sshd", "/data/adb/sshd/etc", "services/sshd/etc", "Host keys & config"),
    _root_folder("services_sshd", "/data/adb/sshd/var", "services/sshd/var", "Runtime data"),
    _root_folder("services_glance", "/data/adb/glance", "services/glance", "Glance data"),
    _root_folder("services_boot", "/data/adb/service.d", "services/service-d", "Magisk boot scripts"),
    _root_folder("services_boot", "/data/adb/modules", "services/modules", "Installed modules"),
    _root_folder("services_boot", "/data/adb/battery-guard.sh", "services/battery-guard", "Battery guard script", kind="file"),
    # Maildir: stable mirror (incremental) and no dot-files (.mbsyncstate is not mail).
    _root_folder(
        "services_mail",
        "/data/adb/mailbackup/Maildir",
        "services/mailbackup/Maildir",
        "Maildir",
        snapshot=False,
        include_hidden=False,
        id="custom.maildir",
    ),
    # Configs & state are timestamped snapshots like the other services (last 5 kept).
    _root_folder(
        "services_mail",
        "/data/adb/mailbackup/state",
        "services/mailbackup/state",
        "State",
    ),
    _root_folder(
        "services_mail",
        "/data/adb/mailbackup/accounts.json",
        "services/mailbackup",
        "Accounts",
        kind="file",
    ),
    _root_folder(
        "services_mail",
        "/data/adb/mailbackup/.mbsyncrc",
        "services/mailbackup",
        "mbsync config",
        kind="file",
    ),
    # telegram-mcp runs from root-only /data/adb: keep its secrets and runner
    # (the git checkout and .venv are rebuildable).
    _root_folder(
        "services_telegram_mcp",
        "/data/adb/telegram-mcp/.env",
        "services/telegram-mcp",
        "Env & secrets",
        kind="file",
    ),
    _root_folder(
        "services_telegram_mcp",
        "/data/adb/telegram-mcp/run.sh",
        "services/telegram-mcp",
        "Run script",
        kind="file",
    ),
    # Dagu & Go supervisord: back up configs, DAGs, and run history (binaries
    # and rotated logs are rebuildable).
    _root_folder(
        "services_dagu",
        "/data/adb/dagu/config.yaml",
        "services/dagu",
        "Config",
        kind="file",
    ),
    _root_folder(
        "services_dagu",
        "/data/adb/dagu/base.yaml",
        "services/dagu",
        "Base config",
        kind="file",
    ),
    _root_folder(
        "services_dagu",
        "/data/adb/dagu/dags",
        "services/dagu/dags",
        "DAG definitions",
    ),
    _root_folder(
        "services_dagu",
        "/data/adb/dagu/data",
        "services/dagu/data",
        "Run history & state",
    ),
    _root_folder(
        "services_process_compose",
        "/data/adb/process-compose/process-compose.yaml",
        "services/process-compose",
        "Config",
        kind="file",
    ),
]

def _selections_for(exporters: list[dict[str, object]]) -> dict[str, dict[str, object]]:
    root_paths = [str(e["path"]) for e in exporters if e.get("root") is True]
    # Only reference groups this phone actually has: an id for an unregistered
    # source is harmless but misleading (e.g. WhatsApp on the moto server).
    chat_apps = sorted(
        {str(e.get("app", "whatsapp")) for e in exporters if e.get("type") == "whatsapp"}
    )
    everything_groups = ["camera", "screens", "media", "editors", "snapshots"]
    if any(str(e.get("group", "")).startswith("downloads") for e in exporters):
        everything_groups.append("downloads")
    everything_groups += chat_apps
    if any(e.get("type") == "telegram" for e in exporters):
        everything_groups.append("telegram")
    everything_groups.append("custom")
    if root_paths:
        everything_groups.append("services")
    selections: dict[str, dict[str, object]] = {
        "gallery": {
            "name": "Gallery",
            "sources": ["camera.images", "camera.videos", "camera.raw", "screenshots"],
        },
        # Every top-level group: unknown ids expand to nothing on the phone, so this
        # keeps working when a phone lacks WhatsApp, Telegram, downloads, etc.
        "everything": {"name": "Everything", "groups": everything_groups},
    }
    if chat_apps:
        selections["whatsapp"] = {"name": "WhatsApp", "groups": chat_apps}
    if any(e.get("type") == "telegram" for e in exporters):
        selections["telegram"] = {"name": "Telegram", "groups": ["telegram"]}
    if root_paths:
        # Reference the whole "services" group: it keeps following the tree.
        selections["services"] = {"name": "Services", "groups": ["services"]}
    incremental = [
        str(e["id"]) for e in exporters if e.get("snapshot") is False and e.get("id")
    ]
    if incremental:
        # Only the stable-mirror sources: re-runs upload just the new files.
        selections["incremental"] = {"name": "Incremental", "sources": incremental}
    return selections


def _schedule_jobs(selections: dict[str, dict[str, object]]) -> list[dict[str, object]]:
    """Daily incremental chat passes, a weekly full pass and the mail window."""
    jobs: list[dict[str, object]] = []
    if "whatsapp" in selections:
        jobs.append(
            {
                "id": "daily-whatsapp",
                "days": [1, 2, 3, 4, 5, 6, 7],
                "hour": 23,
                "minute": 30,
                "recent_days": 2,
                "selection": "whatsapp",
            }
        )
    if "telegram" in selections:
        jobs.append(
            {
                "id": "daily-telegram",
                "days": [1, 2, 3, 4, 5, 6, 7],
                "hour": 23,
                "minute": 45,
                "recent_days": 2,
                "selection": "telegram",
            }
        )
    if "whatsapp" not in selections and "telegram" not in selections:
        jobs.append(
            {
                "id": "daily",
                "days": [1, 2, 3, 4, 5, 6, 7],
                "hour": 23,
                "minute": 30,
                "recent_days": 2,
                "selection": "everything",
            }
        )
    jobs.append({"id": "weekly", "days": [7], "hour": 3, "minute": 15, "selection": "everything"})
    if "incremental" in selections:
        jobs.append(
            {
                "id": "incremental",
                "days": [1, 2, 3, 4, 5, 6, 7],
                "hour": 4,
                "minute": 15,
                "selection": "incremental",
                # A first Maildir pass has hundreds of thousands of files: no
                # batch cut-off and no run deadline (0 = unlimited). rclone reads
                # the Maildir as root directly - no staging copy.
                "batch_limit": 0,
                "max_run_minutes": 0,
                "engine": "rclone",
                "rclone_root": True,
            }
        )
    return jobs


PHONES: dict[str, dict[str, object]] = {
    "rodrigos23fe": {
        "folder": "rodrigos23fe",
        "telegram": True,
        "whatsapp_app": "whatsapp",
        "downloads": False,
        "extra_folders": [],
    },
    "s24fedejaqueline": {
        "folder": "s24fedejaqueline",
        "telegram": False,  # Telegram is not installed on this phone.
        "whatsapp_app": "whatsapp",
        "downloads": True,
        "extra_folders": [],
    },
    "rodrigomotog8power": {
        "folder": "rodrigomotog8power",
        "telegram": False,
        "whatsapp_app": None,  # Home-lab server: no WhatsApp.
        "downloads": False,
        "groups": MOTOG8_GROUPS,
        "extra_folders": MOTOG8_FOLDERS,
    },
}


def _discover_smb() -> dict[str, object]:
    home = Path.home()
    creds: dict[str, str] = {}
    if (home / ".credentials").exists():
        for raw in (home / ".credentials").read_text(encoding="utf-8", errors="ignore").splitlines():
            line = raw.strip()
            if line.startswith("export "):
                line = line[len("export "):]
            if "=" in line and not line.startswith("#"):
                k, v = line.split("=", 1)
                creds[k.strip()] = v.strip().strip('"').strip("'")
    return {
        "host": creds.get("NAS_HOST", ""),
        "port": 445,
        "share": creds.get("NAS_SHARE", ""),
        "base_path": "safe/local/phone",
        "username": creds.get("NAS_USER", ""),
        "password": creds.get("NAS_PASSWORD", ""),
        "domain": "",
        "parallel_enabled": True,
    }


def build_phone_config(phone: str, spec: dict[str, object], base: dict[str, object]) -> dict[str, object]:
    folder = str(spec["folder"])
    telegram_enabled = bool(spec.get("telegram", False))
    exporters: list[dict[str, object]] = _common_app_exporters(bool(spec.get("downloads", False)))
    whatsapp_app = spec.get("whatsapp_app", "whatsapp")
    if whatsapp_app:
        exporters.append(
            {
                "type": "whatsapp",
                "app": str(whatsapp_app),
                "name": "WhatsApp",
                "subtitle": "Media, Databases & Incremental Deltas",
                "parts": ["media", "databases", "deltas"],
                "enabled": True,
            }
        )
    if telegram_enabled:
        exporters.append(
            {
                "type": "telegram",
                "name": "Telegram",
                "subtitle": "Media & Incremental Deltas",
                "parts": ["media", "deltas"],
                "enabled": True,
            }
        )
    for extra in spec.get("extra_folders", []):  # type: ignore[union-attr]
        exporters.append(extra)

    # Chat settings are per-type defaults in `[sources.defaults]`, not top-level
    # tables: a provider can then override them for its own subtree.
    defaults: list[dict[str, object]] = []
    if whatsapp_app:
        wa = dict(base.get("whatsapp", {})) if isinstance(base.get("whatsapp"), dict) else {}
        wa.pop("backup_key_64", None)  # Injected at build time (WHATSAPP_64DIGI_*)
        defaults.append(
            {
                "type": "whatsapp",
                "whatsapp_key_env": f"WHATSAPP_64DIGI_{folder}",
                **wa,
            }
        )
    tg = dict(base.get("telegram", {})) if isinstance(base.get("telegram"), dict) else {}
    tg_entry: dict[str, object] = {"type": "telegram", "enabled": telegram_enabled}
    if telegram_enabled:
        # Credentials only on phones that actually run Telegram.
        tg_entry.update({key: value for key, value in tg.items() if key != "enabled"})
    defaults.append(tg_entry)
    schedule = dict(base.get("schedule", {})) if isinstance(base.get("schedule"), dict) else {}
    schedule.setdefault("wifi_only", True)
    schedule.setdefault("gallery_auto_sync", True)
    schedule.setdefault("home_ssid", "")
    rclone = dict(base.get("rclone", {})) if isinstance(base.get("rclone"), dict) else {}
    rootservice = (
        dict(base.get("rootservice", {}))
        if isinstance(base.get("rootservice"), dict)
        else {}
    )
    selections = _selections_for(exporters)
    # Shared pattern: daily incremental chat passes (WhatsApp, Telegram), a weekly
    # full pass, and an incremental-only mail window on root-backed phones.
    schedule.setdefault("jobs", _schedule_jobs(selections))

    groups = dict(GROUPS)
    groups.update(spec.get("groups", {}))  # type: ignore[arg-type]
    result: dict[str, object] = {
        "device": {"folder": folder},
        "destinations": _base_destinations(base),
        "rclone": rclone,
        "rootservice": rootservice,
        "schedule": schedule,
        "selections": selections,
        "sources": {
            "groups": _used_groups(exporters, groups),
            "exporters": exporters,
            "defaults": defaults,
        },
    }
    return result


def _base_destinations(base: dict[str, object]) -> list[dict[str, object]]:
    """Keeps the base config's destination list (or migrates legacy [smb])."""
    declared = base.get("destinations")
    if isinstance(declared, list) and declared:
        return [dict(entry) for entry in declared if isinstance(entry, dict)]
    smb = base.get("smb") if isinstance(base.get("smb"), dict) else _discover_smb()
    destination = base.get("destination") if isinstance(base.get("destination"), dict) else {}
    dest_type = str(destination.get("type", "smb_nas"))
    return [
        {
            "type": dest_type,
            "name": "S3" if dest_type == "s3" else "NAS",
            "enabled": True,
            **dict(smb),  # type: ignore[arg-type]
        }
    ]


# Layered layout (configs/base + configs/<phone>) consumed by
# `parse_config.py --configs configs --profile <phone>`.
SECTION_FILES: list[tuple[str, tuple[str, ...]]] = [
    ("00-device", ("device",)),
    ("10-destination", ("destination", "smb", "s3", "destinations")),
    ("20-services", ("whatsapp", "telegram", "rclone", "rootservice")),
    ("30-schedule", ("schedule",)),
    ("40-selections", ("selections",)),
    ("50-sources", ("sources",)),
]
MISC_FILE = "90-misc"


def split_sections(data: dict[str, object]) -> dict[str, dict[str, object]]:
    """Splits a config into one file per concern, dropping `[profiles]`."""
    out: dict[str, dict[str, object]] = {}
    assigned: set[str] = set()
    for filename, keys in SECTION_FILES:
        section = {key: data[key] for key in keys if key in data}
        assigned.update(section)
        if section:
            out[filename] = section
    misc = {key: value for key, value in data.items() if key not in assigned and key != "profiles"}
    if misc:
        out[MISC_FILE] = misc
    return out


def config_diff(base: object, override: object) -> object:
    """Only what [override] changes relative to [base] (recursive for tables).

    Lists are replaced as a whole, matching `parse_config.deep_merge`.
    """
    if not isinstance(base, dict) or not isinstance(override, dict):
        return override
    diff: dict[str, object] = {}
    for key, value in override.items():
        sub = config_diff(base.get(key), value)
        if isinstance(sub, dict) and not sub:
            continue
        if not isinstance(sub, dict) and sub == base.get(key):
            continue
        diff[key] = sub
    return diff


LEGACY_DESTINATION_KEYS = ("destination", "smb", "s3")

# Per-phone sections: they must live in configs/<phone>/, never in the shared
# base, or one phone's WhatsApp/Telegram/sources would leak into every other.
PER_PHONE_SECTIONS = ("device", "whatsapp", "telegram", "sources", "selections", "schedule")


def shared_base(
    base: dict[str, object],
    phone_config: dict[str, object] | None = None,
) -> dict[str, object]:
    """The shared base layer: destinations/rclone/rootservice and other global
    settings. Drops `[profiles]`, per-phone sections and legacy destination
    sections superseded by `[[destinations]]` (in the base or the phone config)."""
    shared = dict(base)
    has_destinations = any(
        isinstance(cfg.get("destinations"), list) and cfg.get("destinations")
        for cfg in (shared, phone_config)
        if isinstance(cfg, dict)
    )
    if has_destinations:
        for key in LEGACY_DESTINATION_KEYS:
            shared.pop(key, None)
    for key in PER_PHONE_SECTIONS:
        shared.pop(key, None)
    shared.pop("profiles", None)
    return shared


def write_config_tree(
    root: Path,
    base: dict[str, object],
    phone: str,
    config: dict[str, object],
) -> list[Path]:
    """Writes configs/base/* (shared) and configs/<phone>/* (only differences)."""
    written: list[Path] = []
    root.mkdir(parents=True, exist_ok=True)
    os.chmod(root, 0o700)
    shared = shared_base(base, config)
    layers = [
        (root / "base", shared, "# shared base config"),
        (root / phone, config_diff(shared, config), f"# overrides for {phone} (merged over base)"),
    ]
    for target_dir, data, label in layers:
        target_dir.mkdir(parents=True, exist_ok=True)
        os.chmod(target_dir, 0o700)
        for filename, section in split_sections(data).items():  # type: ignore[arg-type]
            out_path = target_dir / f"{filename}.toml"
            header = (
                f"{label}\n"
                f"# {filename}: {', '.join(section)}\n"
                "# Auto-generated by scripts/device_configs.py (gitignored, 0600).\n"
                "# NEVER commit this file.\n\n"
            )
            out_path.write_text(header + dump_toml(section) + "\n", encoding="utf-8")
            os.chmod(out_path, 0o600)
            written.append(out_path)
    return written


def main(argv: list[str]) -> int:
    import argparse

    parser = argparse.ArgumentParser(description="Generate gitignored per-phone build profiles.")
    parser.add_argument("phones", nargs="*", help="Phone profile names (default: all)")
    parser.add_argument(
        "--layout",
        choices=["file", "dir"],
        default="file",
        help="file: one config.<phone>.local.toml; dir: configs/base + configs/<phone>/*.toml",
    )
    parser.add_argument("--configs-root", default="configs", help="Root for --layout dir")
    args = parser.parse_args(argv)

    repo_root = SCRIPT_DIR.parent
    base = parse_config.load_config(repo_root / "config.toml")
    selected = [p.lower() for p in args.phones] or list(PHONES)
    unknown = [p for p in selected if p not in PHONES]
    if unknown:
        print(f"Unknown phone(s): {', '.join(unknown)}. Known: {', '.join(PHONES)}", file=sys.stderr)
        return 1

    for phone in selected:
        config = build_phone_config(phone, PHONES[phone], base)  # type: ignore[arg-type]
        device_folder = str(config["device"]["folder"])  # type: ignore[index]
        defaults_by_type = {e["type"]: e for e in config["sources"]["defaults"]}  # type: ignore[index]
        telegram = bool(defaults_by_type.get("telegram", {}).get("enabled", False))
        if args.layout == "dir":
            written = write_config_tree(repo_root / args.configs_root, base, phone, config)
            print(
                f"Wrote {len(written)} config file(s) for {phone} under "
                f"{args.configs_root}/ (device folder: {device_folder}, telegram: {telegram})"
            )
            continue
        header = (
            f"# UBack build profile: {phone}\n"
            "# Auto-generated by scripts/device_configs.py (gitignored, 0600).\n"
            "# NEVER commit this file. WhatsApp key comes from WHATSAPP_64DIGI_* at build time.\n\n"
        )
        out_path = repo_root / f"config.{phone}.local.toml"
        out_path.write_text(header + dump_toml(config) + "\n", encoding="utf-8")
        os.chmod(out_path, 0o600)
        print(f"Wrote {out_path.name} (device folder: {device_folder}, telegram: {telegram})")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
