"""The declarative source tree (groups, exporters, providers)."""

from __future__ import annotations

from .exporters import normalize_exporters
from .providers import normalize_providers


def build_source_tree(sources: dict[str, object]) -> dict[str, object]:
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
    if not (groups or exporters or providers):
        return {}
    return {
        "groups": groups,
        "exporters": exporters,
        **({"providers": providers} if providers else {}),
    }
