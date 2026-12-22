"""Named source selections."""

from __future__ import annotations


def build_selections(data: dict[str, object]) -> list[dict[str, object]]:
    selections: list[dict[str, object]] = []
    raw_selections = data.get("selections")
    if isinstance(raw_selections, dict):
        for selection_id, spec in raw_selections.items():
            spec = spec if isinstance(spec, dict) else {}
            name = str(spec.get("name", "")).strip() or str(selection_id)
            raw_sources = spec.get("sources", [])
            sources = []
            if isinstance(raw_sources, list):
                sources = [str(src).strip() for src in raw_sources if str(src).strip()]
            raw_groups = spec.get("groups", [])
            groups = []
            if isinstance(raw_groups, list):
                groups = [str(grp).strip() for grp in raw_groups if str(grp).strip()]
            entry: dict[str, object] = {
                "id": f"sel.{selection_id}",
                "name": name,
                "sourceIds": sources,
            }
            if groups:
                entry["groups"] = groups
            selections.append(entry)
    return selections
