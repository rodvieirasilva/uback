#!/usr/bin/env python3
"""Verify line coverage meets the minimum threshold (default 80%).

Supports LCOV (Dart/Flutter leftovers) and JaCoCo XML (Android/Kotlin).
With JaCoCo, `--include <prefix>` scopes the gate to matching classes, e.g.
the JVM-testable domain, while the report still prints the real total.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


def parse_lcov(path: Path) -> tuple[int, int, dict[str, tuple[int, int]]]:
    files: dict[str, list[int]] = {}
    current: str | None = None
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("SF:"):
            current = line[3:]
            files[current] = [0, 0]
        elif line.startswith("DA:") and current is not None:
            _, count = line[3:].split(",", 1)
            files[current][1] += 1
            if int(count) > 0:
                files[current][0] += 1
    total_hit = sum(v[0] for v in files.values())
    total_found = sum(v[1] for v in files.values())
    return total_hit, total_found, {k: (v[0], v[1]) for k, v in files.items()}


def parse_jacoco(
    path: Path,
    includes: list[str],
    excludes: list[str],
) -> tuple[int, int, dict[str, tuple[int, int]]]:
    root = ET.parse(path).getroot()
    classes: dict[str, tuple[int, int]] = {}
    for pkg in root.findall("package"):
        for cls in pkg.findall("class"):
            name = cls.get("name", "").replace("/", ".")
            for counter in cls.findall("counter"):
                if counter.get("type") != "LINE":
                    continue
                covered = int(counter.get("covered", 0))
                missed = int(counter.get("missed", 0))
                if covered + missed:
                    classes[name] = (covered, covered + missed)
    scoped = {
        name: value
        for name, value in classes.items()
        if (not includes or any(name.startswith(prefix) for prefix in includes))
        and not any(name.startswith(prefix) for prefix in excludes)
    }
    return (
        sum(v[0] for v in scoped.values()),
        sum(v[1] for v in scoped.values()),
        scoped,
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Check line coverage threshold.")
    parser.add_argument(
        "coverage_path",
        nargs="?",
        default="android/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml",
        help="Path to lcov.info or JaCoCo XML",
    )
    parser.add_argument(
        "--min",
        type=float,
        default=80.0,
        help="Minimum required coverage percentage (default: 80.0)",
    )
    parser.add_argument(
        "--include",
        action="append",
        default=[],
        metavar="CLASS_PREFIX",
        help="JaCoCo only: count just classes whose name starts with this prefix (repeatable)",
    )
    parser.add_argument(
        "--exclude",
        action="append",
        default=[],
        metavar="CLASS_PREFIX",
        help="JaCoCo only: drop classes whose name starts with this prefix (repeatable)",
    )
    args = parser.parse_args()

    coverage_file = Path(args.coverage_path)
    if not coverage_file.exists():
        print(f"ERROR: Coverage file not found: {coverage_file}", file=sys.stderr)
        return 2

    if coverage_file.suffix.lower() == ".xml":
        total_hit, total_found, files = parse_jacoco(coverage_file, args.include, args.exclude)
    else:
        total_hit, total_found, files = parse_lcov(coverage_file)
    pct = (total_hit / total_found * 100.0) if total_found else 0.0

    scope = f" ({len(args.include)} included prefixes)" if args.include else ""
    print(
        f"Line Coverage{scope}: {total_hit}/{total_found} ({pct:.1f}%) "
        f"- threshold >= {args.min:.1f}%"
    )
    for fname, (hit, found) in sorted(
        files.items(),
        key=lambda kv: (kv[1][0] / kv[1][1] if kv[1][1] else 1.0),
    ):
        fpct = (hit / found * 100.0) if found else 100.0
        print(f"  {fpct:5.1f}% ({hit:3d}/{found:3d}) {fname}")

    if pct < args.min:
        print(f"FAIL: Coverage {pct:.1f}% is below required {args.min:.1f}%", file=sys.stderr)
        return 1

    print(f"OK: Coverage {pct:.1f}% meets >= {args.min:.1f}% requirement.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
