"""[[sources.exporters]] normalization."""

from __future__ import annotations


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
