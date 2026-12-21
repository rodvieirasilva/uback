#!/usr/bin/env python3
"""Write config.schema.json from the model in config_schema.py, or check it.

Usage:
  python3 scripts/generate_config_schema.py            # regenerate
  python3 scripts/generate_config_schema.py --check    # exit 1 when stale
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys

import config_schema

REPO_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SCHEMA = REPO_ROOT / "config.schema.json"


def render_schema() -> str:
    return json.dumps(config_schema.build_schema(), indent=2, ensure_ascii=False) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--check", action="store_true", help="fail when the schema is stale")
    parser.add_argument("--schema", type=Path, default=DEFAULT_SCHEMA, help=argparse.SUPPRESS)
    args = parser.parse_args(argv)

    rendered = render_schema()
    if args.check:
        current = args.schema.read_text(encoding="utf-8") if args.schema.exists() else ""
        if current != rendered:
            print(
                f"{args.schema} is stale; run `mise run config-schema`",
                file=sys.stderr,
            )
            return 1
        print(f"{args.schema} is up to date")
        return 0

    args.schema.write_text(rendered, encoding="utf-8")
    print(f"Wrote {args.schema}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
