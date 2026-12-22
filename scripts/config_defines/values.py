"""Small value coercions shared by the defines builders."""

from __future__ import annotations


def as_int(value: object, fallback: int) -> int:
    try:
        return int(value)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return fallback
