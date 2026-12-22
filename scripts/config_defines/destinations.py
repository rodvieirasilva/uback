"""Destination and transfer-engine defines (SMB, S3, rclone)."""

from __future__ import annotations

import json

from .values import as_int


def destination_type(data: dict[str, object]) -> str:
    destination = data.get("destination", {})
    if isinstance(destination, dict) and destination.get("type"):
        return str(destination["type"])
    return "smb_nas"


def build_destinations(data: dict[str, object]) -> list[dict[str, object]]:
    destinations: list[dict[str, object]] = []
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
                    "port": as_int(entry.get("port", 445), 445),
                    "share": str(entry.get("share", "")),
                    "basePath": str(entry.get("base_path", "")),
                    "username": str(entry.get("username", "")),
                    "password": str(entry.get("password", "")),
                    "domain": str(entry.get("domain", "")),
                }
            )
    return destinations


def smb_defines(data: dict[str, object]) -> dict[str, str]:
    smb = data.get("smb", {})
    smb = smb if isinstance(smb, dict) else {}
    return {
        "UBACK_SMB_HOST": str(smb.get("host", "")),
        "UBACK_SMB_PORT": str(smb.get("port", 445)),
        "UBACK_SMB_SHARE": str(smb.get("share", "")),
        "UBACK_SMB_BASE_PATH": str(smb.get("base_path", "")),
        "UBACK_SMB_USERNAME": str(smb.get("username", "")),
        "UBACK_SMB_PASSWORD": str(smb.get("password", "")),
        "UBACK_SMB_DOMAIN": str(smb.get("domain", "")),
        "UBACK_SMB_PARALLEL": "true" if bool(smb.get("parallel_enabled", False)) else "false",
    }


def rclone_defines(data: dict[str, object]) -> dict[str, str]:
    rclone = data.get("rclone", {})
    rclone = rclone if isinstance(rclone, dict) else {}
    return {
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
    }
