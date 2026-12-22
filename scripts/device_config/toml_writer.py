"""Minimal TOML writer for the generated phone profiles."""

from __future__ import annotations

import json


def _bare_key(key: str) -> bool:
    return bool(key) and all(c.isalnum() or c in "-_" for c in key)


def _fmt_key(key: str) -> str:
    return key if _bare_key(key) else json.dumps(key)


def _fmt_value(value: object) -> str:
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (int, float)):
        return str(value)
    if isinstance(value, list):
        return "[" + ", ".join(_fmt_value(v) for v in value) + "]"
    return json.dumps(str(value))


def dump_toml(data: dict[str, object], prefix: list[str] | None = None) -> str:
    """Minimal TOML writer: scalars, tables and arrays of tables."""
    prefix = prefix or []
    lines: list[str] = []
    scalars = {
        k: v
        for k, v in data.items()
        if not isinstance(v, dict) and not (isinstance(v, list) and v and isinstance(v[0], dict))
    }
    tables = {k: v for k, v in data.items() if isinstance(v, dict)}
    arrays = {
        k: v
        for k, v in data.items()
        if isinstance(v, list) and v and isinstance(v[0], dict)
    }
    if prefix and (scalars or tables or arrays):
        lines.append(f"[{'.'.join(_fmt_key(p) for p in prefix)}]")
    for key, value in scalars.items():
        lines.append(f"{_fmt_key(key)} = {_fmt_value(value)}")
    for key, table in tables.items():
        block = dump_toml(table, prefix + [key])  # type: ignore[arg-type]
        if block:
            lines.append("")
            lines.append(block)
    for key, entries in arrays.items():
        for entry in entries:  # type: ignore[union-attr]
            lines.append("")
            lines.append(f"[[{'.'.join(_fmt_key(p) for p in prefix + [key])}]]")
            lines.append(dump_toml(entry, None).strip())  # type: ignore[arg-type]
    return "\n".join(line for line in lines if line is not None).strip("\n")
