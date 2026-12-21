#!/usr/bin/env python3
"""Validate UBack TOML/JSON configs against config.schema.json.

Never prints config values: only file names, JSON-pointer paths and messages.

Usage:
  python3 scripts/validate_config.py                       # config.example.toml
  python3 scripts/validate_config.py config.toml config.phone.local.toml
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import tomllib

import config_schema
import schema_validator

REPO_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_TARGET = REPO_ROOT / "config.example.toml"


def load_document(path: Path) -> object:
    if path.suffix.lower() == ".json":
        return json.loads(path.read_text(encoding="utf-8"))
    with path.open("rb") as handle:
        return tomllib.load(handle)


def validate_file(path: Path, validator: schema_validator.SchemaValidator) -> list[str]:
    try:
        document = load_document(path)
    except (OSError, tomllib.TOMLDecodeError, json.JSONDecodeError) as error:
        return [f"/: cannot read config: {error}"]
    return validator.validate(document)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument(
        "files",
        nargs="*",
        type=Path,
        help="TOML/JSON configs (default: config.example.toml)",
    )
    args = parser.parse_args(argv)

    validator = schema_validator.SchemaValidator(config_schema.build_schema())
    failed = False
    for path in args.files or [DEFAULT_TARGET]:
        errors = validate_file(path, validator)
        if not errors:
            print(f"{path}: OK")
            continue
        failed = True
        print(f"{path}: {len(errors)} error(s)")
        for error in errors:
            print(f"  {error}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
