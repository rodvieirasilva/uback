"""Chat (WhatsApp/Telegram) defines, including the WhatsApp key override."""

from __future__ import annotations

import os

from .source_defaults import source_defaults


def merged_chat_tables(
    data: dict[str, object],
) -> tuple[dict[str, object], dict[str, object]]:
    """Legacy top-level chat tables with `[sources.defaults]` merged over them."""
    whatsapp = data.get("whatsapp", {})
    whatsapp = whatsapp if isinstance(whatsapp, dict) else {}
    telegram = dict(data.get("telegram", {})) if isinstance(data.get("telegram"), dict) else {}
    defaults = source_defaults(data)
    return (
        {**whatsapp, **defaults.get("whatsapp", {})},
        {**telegram, **defaults.get("telegram", {})},
    )


def whatsapp_key(whatsapp: dict[str, object]) -> str:
    key = os.environ.get("UBACK_WHATSAPP_KEY_OVERRIDE")
    if key is None:
        return str(whatsapp.get("whatsapp_key") or whatsapp.get("backup_key_64", ""))
    return key.strip()


def chat_defines(data: dict[str, object]) -> dict[str, str]:
    whatsapp, telegram = merged_chat_tables(data)
    return {
        "UBACK_WHATSAPP_KEY": whatsapp_key(whatsapp),
        "UBACK_TELEGRAM_API_ID": str(telegram.get("api_id", "")),
        "UBACK_TELEGRAM_API_HASH": str(telegram.get("api_hash", "")),
        "UBACK_TELEGRAM_PHONE": str(telegram.get("phone_number", "")),
        "UBACK_TELEGRAM_PASSWORD": str(telegram.get("password", "")),
    }
