"""[sources.defaults] normalization: per-type settings keyed by type."""

from __future__ import annotations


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
