#!/usr/bin/env python3
"""Generate gitignored per-phone build profiles: `config.<phone>.local.toml` (0600).

Thin CLI over the device_config package: device_catalog (data), phone_profile
(assembly) and layered_config (configs/base + configs/<phone>).

Every profile is a standalone config for `scripts/build_device_apks.py`:
base values are taken from `config.toml` when present (or auto-discovered from
~/.credentials / ~/NAS), then phone-specific overrides are applied.

NEVER prints secrets. Output files are gitignored (`*.local.toml`).

Usage: python3 scripts/device_configs.py [phone ...]
"""

from __future__ import annotations

from pathlib import Path
import sys

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))

from device_config.cli import main  # noqa: E402

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
