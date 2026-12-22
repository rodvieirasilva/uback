"""The source catalog: groups, exporters and per-phone specs.

Data only: the phone profile assembly lives in phone_profile.py.
"""

from __future__ import annotations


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
