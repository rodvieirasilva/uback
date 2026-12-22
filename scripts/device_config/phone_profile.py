"""Assembles one phone's config from the catalog, the base config and credentials."""

from __future__ import annotations

from lib import credentials

from . import device_catalog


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


def _discover_smb() -> dict[str, object]:
    # Phone discovery has always read only ~/.credentials and kept the share
    # name verbatim; the extra credential files are for init_config_from_env.
    smb = credentials.discover_smb(extra_sources=False, normalize_share=False)
    return {**smb.as_table(), "parallel_enabled": True}


def build_phone_config(phone: str, spec: dict[str, object], base: dict[str, object]) -> dict[str, object]:
    folder = str(spec["folder"])
    telegram_enabled = bool(spec.get("telegram", False))
    exporters: list[dict[str, object]] = device_catalog._common_app_exporters(
        bool(spec.get("downloads", False))
    )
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

    groups = dict(device_catalog.GROUPS)
    groups.update(spec.get("groups", {}))  # type: ignore[arg-type]
    result: dict[str, object] = {
        "device": {"folder": folder},
        "destinations": _base_destinations(base),
        "rclone": rclone,
        "rootservice": rootservice,
        "schedule": schedule,
        "selections": selections,
        "sources": {
            "groups": device_catalog._used_groups(exporters, groups),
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
