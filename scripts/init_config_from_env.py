#!/usr/bin/env python3
"""Auto-discover NAS SMB parameters from ~/.credentials, ~/.smbcredentials, and ~/NAS,
write gitignored config.toml (0600), and test the SMB connection without printing secrets."""

from __future__ import annotations

import os
from pathlib import Path
import sys

from lib import credentials


def toml_escape(val: str) -> str:
    return val.replace("\\", "\\\\").replace('"', '\\"')


def main() -> int:
    repo_root = Path(__file__).resolve().parent.parent
    smb = credentials.discover_smb(Path.home())

    if not smb.complete:
        print(
            "ERROR: Could not auto-discover NAS host/share from ~/.credentials or ~/NAS.",
            file=sys.stderr,
        )
        return 1

    config_path = repo_root / "config.toml"
    content = (
        "# Auto-generated local NAS defaults (gitignored - NEVER commit)\n"
        "[smb]\n"
        f'host = "{toml_escape(smb.host)}"\n'
        f"port = {smb.port}\n"
        f'share = "{toml_escape(smb.share)}"\n'
        f'base_path = "{toml_escape(smb.base_path)}"\n'
        f'username = "{toml_escape(smb.username)}"\n'
        f'password = "{toml_escape(smb.password)}"\n'
        'domain = ""\n'
    )
    config_path.write_text(content, encoding="utf-8")
    os.chmod(config_path, 0o600)

    print(
        f"Wrote {config_path} (0600): host={smb.host}, port={smb.port}, share={smb.share}, "
        f"base_path={smb.base_path}, username={smb.username}, password=<REDACTED>"
    )

    # Test real SMB2/SMB3 authentication and base_path access
    try:
        from impacket.smbconnection import SMBConnection

        conn = SMBConnection(smb.host, smb.host, sess_port=smb.port, timeout=10)
        conn.login(smb.username, smb.password)
        tid = conn.connectTree(smb.share)
        entries = conn.listPath(smb.share, f"{smb.base_path}/*")
        folders = sorted(
            e.get_longname()
            for e in entries
            if e.is_directory() and e.get_longname() not in (".", "..")
        )
        conn.disconnectTree(tid)
        conn.logoff()
        print(f"SMB connection OK -> smb://{smb.host}:{smb.port}/{smb.share}/{smb.base_path}")
        print(f"Existing device folders under {smb.base_path}: {folders}")
    except Exception as exc:
        print(f"ERROR: SMB connection test failed: {exc}", file=sys.stderr)
        return 1

    return 0


if __name__ == "__main__":
    sys.exit(main())
