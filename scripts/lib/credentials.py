"""One parser for the local NAS credential files.

Reads the same sources everywhere: ``~/.credentials`` (``NAS_*`` and
``WHATSAPP_64DIGI_*``), ``~/.smbcredentials`` (``username``/``password``) and the
``~/NAS`` gvfs symlink (``server=...,share=...,user=...``).

Callers never print values from these files.
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
import re

from lib import constants


def parse_env_file(path: Path) -> dict[str, str]:
    """Parses ``KEY=value`` lines: optional ``export``, quotes stripped, ``#`` comments."""
    values: dict[str, str] = {}
    if not path.exists():
        return values
    for raw in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[len("export ") :].strip()
        if "=" not in line:
            continue
        key, val = line.split("=", 1)
        values[key.strip()] = val.strip().strip('"').strip("'")
    return values


def parse_nas_symlink(path: Path) -> dict[str, str]:
    """Extracts host/share/username from a gvfs symlink target."""
    result: dict[str, str] = {}
    if not path.is_symlink():
        return result
    target = str(path.readlink())
    for field, key in (("server", "host"), ("share", "share"), ("user", "username")):
        match = re.search(rf"{field}=([^,/]+)", target)
        if match:
            result[key] = match.group(1)
    return result


@dataclass(frozen=True)
class SmbCredentials:
    """NAS SMB settings resolved from the local credential files."""

    host: str = ""
    port: int = constants.DEFAULT_SMB_PORT
    share: str = ""
    base_path: str = constants.DEFAULT_SMB_BASE_PATH
    username: str = ""
    password: str = ""
    domain: str = ""

    @property
    def complete(self) -> bool:
        """True when host and share were discovered."""
        return bool(self.host and self.share)

    def as_table(self) -> dict[str, object]:
        """The ``[smb]``-shaped mapping used by configs and the build scripts."""
        return {
            "host": self.host,
            "port": self.port,
            "share": self.share,
            "base_path": self.base_path,
            "username": self.username,
            "password": self.password,
            "domain": self.domain,
        }


def discover_smb(
    home: Path | None = None,
    *,
    extra_sources: bool = True,
    normalize_share: bool = True,
) -> SmbCredentials:
    """Resolves the NAS SMB settings from the credential files.

    ``extra_sources`` also consults ``~/.smbcredentials`` and ``~/NAS``; disable
    it for callers that historically only read ``~/.credentials``.
    ``normalize_share`` strips slashes around the share name.
    """
    home = home or Path.home()
    creds = parse_env_file(home / ".credentials")
    smb_creds = parse_env_file(home / ".smbcredentials") if extra_sources else {}
    gvfs = parse_nas_symlink(home / "NAS") if extra_sources else {}

    share = creds.get("NAS_SHARE") or gvfs.get("share") or ""
    if normalize_share:
        share = share.strip("/\\")
    return SmbCredentials(
        host=creds.get("NAS_HOST") or gvfs.get("host") or "",
        share=share,
        username=creds.get("NAS_USER") or smb_creds.get("username") or gvfs.get("username") or "",
        password=creds.get("NAS_PASSWORD") or smb_creds.get("password") or "",
    )


def load_prefixed_env(path: Path | None, prefix: str) -> dict[str, str]:
    """Non-empty ``<prefix>*`` entries from a credential file, sorted by name."""
    values = parse_env_file(path) if path else {}
    found = {
        key: value
        for key, value in values.items()
        if key.startswith(prefix) and value
    }
    return dict(sorted(found.items()))
