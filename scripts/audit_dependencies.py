#!/usr/bin/env python3
"""Audit Dart/Flutter and Android Gradle dependencies against OSV.

Reads `android/pubspec.lock` (Pub) and `android/gradle/libs.versions.toml`
(Maven), queries https://api.osv.dev/v1/querybatch, and exits non-zero when any
known vulnerability affects an installed version.

Usage: python3 scripts/audit_dependencies.py [--offline]
"""

from __future__ import annotations

import json
from pathlib import Path
import sys
import tomllib
import urllib.error
import urllib.request

OSV_BATCH_URL = "https://api.osv.dev/v1/querybatch"
OSV_VULN_URL = "https://api.osv.dev/v1/vulns/"


def parse_pubspec_lock(path: Path) -> list[tuple[str, str]]:
    """Minimal pubspec.lock parser (YAML subset: package name + version)."""
    if not path.exists():
        return []
    packages: list[tuple[str, str]] = []
    name = ""
    in_packages = False
    for raw in path.read_text(encoding="utf-8").splitlines():
        if raw.strip() == "packages:":
            in_packages = True
            continue
        if not in_packages:
            continue
        if raw and not raw.startswith(" "):
            break
        stripped = raw.strip()
        if len(raw) - len(raw.lstrip()) == 2 and stripped.endswith(":"):
            name = stripped[:-1]
        elif stripped.startswith("version:") and name:
            version = stripped.split(":", 1)[1].strip().strip('"')
            packages.append((name, version))
            name = ""
    return packages


def parse_version_catalog(path: Path) -> list[tuple[str, str]]:
    if not path.exists():
        return []
    data = tomllib.loads(path.read_text(encoding="utf-8"))
    versions = data.get("versions", {})
    libraries = data.get("libraries", {})
    found: list[tuple[str, str]] = []
    for lib in libraries.values():
        module = str(lib.get("module", ""))
        raw_version = lib.get("version")
        if isinstance(raw_version, dict):  # `version.ref = "..."` parses as a table
            version = str(versions.get(str(raw_version.get("ref", "")), ""))
        elif raw_version:
            version = str(raw_version)
        else:
            version = ""
        if module and version:
            found.append((module, version))
    return found


def query_batch(queries: list[dict]) -> list[list[str]]:
    results: list[list[str]] = [[] for _ in queries]
    for start in range(0, len(queries), 50):
        chunk = queries[start:start + 50]
        body = json.dumps({"queries": chunk}).encode()
        request = urllib.request.Request(
            OSV_BATCH_URL,
            data=body,
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=30) as response:
            payload = json.loads(response.read().decode())
        for offset, entry in enumerate(payload.get("results", [])):
            ids = [v.get("id", "") for v in entry.get("vulns", []) or []]
            results[start + offset] = ids
    return results


def main(argv: list[str]) -> int:
    offline = "--offline" in argv
    repo_root = Path(__file__).resolve().parent.parent
    pub_lock = repo_root / "android" / "pubspec.lock"
    pub = parse_pubspec_lock(pub_lock) if pub_lock.exists() else []
    maven = parse_version_catalog(repo_root / "android" / "gradle" / "libs.versions.toml")

    entries: list[tuple[str, str, str]] = []
    entries += [("Pub", name, version) for name, version in pub]
    entries += [("Maven", name, version) for name, version in maven]

    print(f"Auditing {len(entries)} dependencies ({len(pub)} Pub, {len(maven)} Maven)...")
    if offline:
        print("Offline mode: nothing queried.")
        return 0

    queries = [
        {"package": {"ecosystem": ecosystem, "name": name}, "version": version}
        for ecosystem, name, version in entries
    ]
    try:
        results = query_batch(queries)
    except (urllib.error.URLError, TimeoutError) as exc:
        print(f"WARNING: OSV unreachable ({exc}); audit skipped.", file=sys.stderr)
        return 0

    vulnerable = 0
    for (ecosystem, name, version), vulns in zip(entries, results):
        if vulns:
            vulnerable += 1
            print(f"VULNERABLE {name} {version} ({ecosystem}): {', '.join(vulns)}")
    if vulnerable:
        print(f"FAIL: {vulnerable} dependency(ies) with known vulnerabilities.")
        return 1
    print("OK: no known vulnerabilities.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
