#!/usr/bin/env python3
"""Declarative model of UBack's TOML/JSON config, emitted as JSON Schema.

The config shape is owned by two places and this model mirrors both:

- ``scripts/parse_config.py`` (compile-time TOML -> native defaults)
- ``android/src/main/kotlin/.../config/`` (on-device ``config.d`` loader)

Keep it aligned with ``config.example.toml``: the script tests validate the
example against the generated schema, and ``mise run config-schema`` rewrites
``config.schema.json`` from this file.
"""

from __future__ import annotations

from typing import Any

import parse_config

SCHEMA_TITLE = "UBack configuration"
SCHEMA_DESCRIPTION = (
    "TOML/JSON configuration for UBack. Unknown keys are tolerated where the "
    "runtime ignores them; source entries keep extra keys as overrides."
)

DESTINATION_TYPES = ("smb_nas", "s3")
EXPORTER_TYPES = ("app", "folder", "file", "whatsapp", "telegram")
MEDIA_KINDS = ("image", "video", "audio", "document", "other")
SCHEDULE_MODES = ("copy", "crop")
TRANSFER_ENGINES = ("smb", "rclone", "rootservice")
RCLONE_VERIFY = ("files", "folder", "none")
EXPORT_FORMATTERS = ("date", "mirror", "snapshot", "flat", "template")
CHAT_PARTS = ("media", "databases", "deltas")
RETENTION_KEYS = ("services", "whatsapp", "contacts", "sms", "callLogs", "other")
PATH_PROVIDER_TYPES = ("media", "folder", "root")


# --- small builders -------------------------------------------------------


def _str() -> dict[str, Any]:
    return {"type": "string"}


def _bool() -> dict[str, Any]:
    return {"type": "boolean"}


def _int(minimum: int | None = None, maximum: int | None = None) -> dict[str, Any]:
    schema: dict[str, Any] = {"type": "integer"}
    if minimum is not None:
        schema["minimum"] = minimum
    if maximum is not None:
        schema["maximum"] = maximum
    return schema


def _string_array() -> dict[str, Any]:
    return {"type": "array", "items": _str()}


def _enum(*values: str) -> dict[str, Any]:
    return {"enum": list(values)}


def _ref(name: str) -> dict[str, Any]:
    return {"$ref": f"#/$defs/{name}"}


def _object(
    properties: dict[str, Any] | None = None,
    *,
    required: list[str] | None = None,
    additional: bool | dict[str, Any] = True,
) -> dict[str, Any]:
    schema: dict[str, Any] = {"type": "object"}
    if properties:
        schema["properties"] = properties
    if required:
        schema["required"] = required
    schema["additionalProperties"] = additional
    return schema


# --- shared shapes --------------------------------------------------------


def _transfer_properties() -> dict[str, Any]:
    """SMB/S3 connection keys shared by destinations and the legacy tables."""
    return {
        "host": _str(),
        "port": _int(1, 65535),
        "share": _str(),
        "base_path": _str(),
        "username": _str(),
        "password": _str(),
        "domain": _str(),
        "parallel_enabled": _bool(),
    }


def _destination() -> dict[str, Any]:
    return {
        **_object(
            {
                "id": _str(),
                "type": _enum(*DESTINATION_TYPES),
                "name": _str(),
                "enabled": _bool(),
                **_transfer_properties(),
            }
        ),
        "allOf": [
            {
                "if": {"properties": {"type": {"const": "smb_nas"}}},
                "then": {"required": ["host", "share"]},
            },
            {
                # `required` keeps a typeless entry (default smb_nas) out of this branch.
                "if": {"required": ["type"], "properties": {"type": {"const": "s3"}}},
                "then": {"required": ["host", "share", "username", "password"]},
            },
        ],
    }


def _exporter() -> dict[str, Any]:
    return _object(
        {
            "group": _str(),
            "type": _enum(*EXPORTER_TYPES),
            "id": _str(),
            "name": _str(),
            "subtitle": _str(),
            "folder": _str(),
            "path": _str(),
            "include": _string_array(),
            "media": {"type": "array", "items": _enum(*MEDIA_KINDS)},
            "enabled": _bool(),
            "root": _bool(),
            "include_hidden": _bool(),
            "snapshot": _bool(),
            "parts": {"type": "array", "items": _enum(*CHAT_PARTS)},
            "app": _str(),
            "formatter": _enum(*EXPORT_FORMATTERS),
            "template": _str(),
            "retention": _int(0),
        },
        required=["type"],
    )


def _provider_export() -> dict[str, Any]:
    return _object(
        {"formatter": _enum(*EXPORT_FORMATTERS), "template": _str()},
        additional=False,
    )


def _provider_variant() -> dict[str, Any]:
    return _object(
        {
            "name": _str(),
            "engine": _str(),
            "formatter": _enum(*EXPORT_FORMATTERS),
            "template": _str(),
        },
        additional=False,
    )


def _provider() -> dict[str, Any]:
    return {
        **_object(
            {
                "id": _str(),
                "type": _enum(*sorted(parse_config.PROVIDER_TYPES)),
                "parent": _str(),
                "name": _str(),
                "paths": _string_array(),
                "destination": _str(),
                "media_types": {"type": "array", "items": _enum(*MEDIA_KINDS)},
                "include": _string_array(),
                "include_hidden": _bool(),
                "enabled_by_default": _bool(),
                "settings": _str(),
                "export": _ref("providerExport"),
                "variants": {"type": "array", "items": _ref("providerVariant")},
            },
            required=["id"],
        ),
        "allOf": [
            {
                "if": {
                    "required": ["type"],
                    "properties": {"type": {"enum": list(PATH_PROVIDER_TYPES)}},
                },
                "then": {"required": ["paths"]},
            }
        ],
    }


def _source_group() -> dict[str, Any]:
    return _object({"name": _str(), "parent": _str()}, additional=False)


def _source_default() -> dict[str, Any]:
    return _object(
        {
            "type": _str(),
            "enabled": _bool(),
            "whatsapp_key": _str(),
            "whatsapp_key_env": _str(),
            "api_id": {"type": ["string", "integer"]},
            "api_hash": _str(),
            "phone_number": {"type": ["string", "integer"]},
            "password": _str(),
        }
    )


def _selection() -> dict[str, Any]:
    return _object(
        {"name": _str(), "sources": _string_array(), "groups": _string_array()}
    )


def _schedule_job() -> dict[str, Any]:
    return _object(
        {
            "id": _str(),
            "days": {"type": "array", "items": _int(1, 7), "uniqueItems": True},
            "hour": _int(0, 23),
            "minute": _int(0, 59),
            "enabled": _bool(),
            "recent_days": _int(0),
            "selection": _str(),
            "batch_limit": _int(0),
            "max_run_minutes": _int(0),
            "mode": _enum(*SCHEDULE_MODES),
            "engine": _enum(*TRANSFER_ENGINES),
            "rclone_root": _bool(),
            "rclone_args": _string_array(),
            "rclone_verify": _enum(*RCLONE_VERIFY),
        }
    )


def _schedule() -> dict[str, Any]:
    return _object(
        {
            "enabled": _bool(),
            "wifi_only": _bool(),
            "gallery_auto_sync": _bool(),
            "mode": _enum(*SCHEDULE_MODES),
            "home_ssid": _str(),
            "jobs": {"type": "array", "items": _ref("scheduleJob")},
        }
    )


def _device() -> dict[str, Any]:
    return _object({"folder": _str(), "whatsapp_key_env": _str()})


def _whatsapp() -> dict[str, Any]:
    return _object(
        {
            "backup_key_64": _str(),
            "whatsapp_key": _str(),
            "whatsapp_key_env": _str(),
            "enabled": _bool(),
        }
    )


def _telegram() -> dict[str, Any]:
    return _object(
        {
            "enabled": _bool(),
            "api_id": {"type": ["string", "integer"]},
            "api_hash": _str(),
            "phone_number": {"type": ["string", "integer"]},
            "password": _str(),
        }
    )


def _rclone() -> dict[str, Any]:
    return _object(
        {
            "enabled": _bool(),
            "path": _str(),
            "root": _bool(),
            "verify": _enum(*RCLONE_VERIFY),
            "args": _string_array(),
        }
    )


def _sources() -> dict[str, Any]:
    return _object(
        {
            "groups": {
                "type": "object",
                "additionalProperties": _ref("sourceGroup"),
            },
            "exporters": {"type": "array", "items": _ref("exporter")},
            "providers": {"type": "array", "items": _ref("provider")},
            "defaults": {
                "anyOf": [
                    {
                        "type": "array",
                        "items": {"allOf": [_ref("sourceDefault"), {"required": ["type"]}]},
                    },
                    {"type": "object", "additionalProperties": _ref("sourceDefault")},
                ]
            },
        }
    )


def _retention() -> dict[str, Any]:
    return _object(
        {key: _int(0) for key in RETENTION_KEYS},
        additional=_int(0),
    )


# --- entry point ----------------------------------------------------------


def build_schema() -> dict[str, Any]:
    """The full JSON Schema (draft 2020-12) for a UBack config document."""
    return {
        "$schema": "https://json-schema.org/draft/2020-12/schema",
        "title": SCHEMA_TITLE,
        "description": SCHEMA_DESCRIPTION,
        "type": "object",
        "properties": {
            "schema_version": {
                "type": ["integer", "string"],
                "minimum": 1,
                "pattern": "^[0-9]+$",
                "description": (
                    f"This UBack supports up to schema_version "
                    f"{parse_config.SUPPORTED_SCHEMA_VERSION}; newer ones are rejected."
                ),
            },
            "destinations": {"type": "array", "items": _ref("destination")},
            "destination": _object(
                {
                    "type": _enum(*DESTINATION_TYPES),
                    "id": _str(),
                    "name": _str(),
                    "enabled": _bool(),
                    **_transfer_properties(),
                }
            ),
            "smb": _object(_transfer_properties()),
            "s3": _object(
                {
                    "endpoint": _str(),
                    "bucket": _str(),
                    "region": _str(),
                    "access_key": _str(),
                    "secret_key": _str(),
                    "prefix": _str(),
                    **_transfer_properties(),
                }
            ),
            "device": _device(),
            "whatsapp": _whatsapp(),
            "telegram": _telegram(),
            "rclone": _rclone(),
            "rootservice": _object({"enabled": _bool()}),
            "schedule": _schedule(),
            "selections": {"type": "object", "additionalProperties": _ref("selection")},
            "sources": _sources(),
            "profiles": {"type": "object", "additionalProperties": {"$ref": "#"}},
            "retention": _retention(),
            "enable_telegram": _bool(),
        },
        "additionalProperties": True,
        "$defs": {
            "destination": _destination(),
            "exporter": _exporter(),
            "provider": _provider(),
            "providerExport": _provider_export(),
            "providerVariant": _provider_variant(),
            "sourceDefault": _source_default(),
            "sourceGroup": _source_group(),
            "scheduleJob": _schedule_job(),
            "selection": _selection(),
        },
    }
