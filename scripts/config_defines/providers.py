"""[[sources.providers]] normalization (docs/SOURCES.md)."""

from __future__ import annotations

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
