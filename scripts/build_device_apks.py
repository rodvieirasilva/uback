#!/usr/bin/env python3
"""Build per-phone local release APKs from `config.<phone>.local.toml` files.

Strictly local helper: NEVER prints credentials/keys and writes APKs only to gitignored
`dist-local/`. Each phone profile may carry its own destination, device folder, Telegram
toggle and `[sources]` layout. The WhatsApp 64-digit key is injected from
`WHATSAPP_64DIGI_*` env vars (or ~/.credentials) and never written to any file.

Usage:
  python3 scripts/build_device_apks.py                    # build every discovered phone
  python3 scripts/build_device_apks.py rodrigos23fe s24fedejaqueline  # build selected phones
  python3 scripts/build_device_apks.py --push-downloads   # also push APKs to the phone
"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))
import parse_config  # noqa: E402

KEY_ENV_PREFIX = "WHATSAPP_64DIGI_"
ENV_LINE_RE = re.compile(r"^(?:export\s+)?(WHATSAPP_64DIGI_[A-Za-z0-9_]+)\s*=\s*(.+)$")
PHONE_CONFIG_RE = re.compile(r"^config\.(?P<phone>[A-Za-z0-9_-]+)\.local\.toml$")


def load_whatsapp_key_envs(credentials_path: Path | None) -> dict[str, str]:
    found: dict[str, str] = {}
    if credentials_path and credentials_path.exists():
        for raw_line in credentials_path.read_text(encoding="utf-8", errors="ignore").splitlines():
            line = raw_line.strip()
            if not line or line.startswith("#"):
                continue
            m = ENV_LINE_RE.match(line)
            if m:
                val = m.group(2).strip().strip('"').strip("'")
                if val:
                    found[m.group(1)] = val
    for k, v in os.environ.items():
        if k.startswith(KEY_ENV_PREFIX) and v.strip():
            found[k] = v.strip()
    return dict(sorted(found.items()))


def discover_phone_configs(repo_root: Path) -> dict[str, Path]:
    found: dict[str, Path] = {}
    for path in sorted(repo_root.glob("config.*.local.toml")):
        m = PHONE_CONFIG_RE.match(path.name)
        if m:
            found[m.group("phone")] = path
    return found


def discover_phone_dirs(configs_root: Path) -> dict[str, Path]:
    """Phone profile directories under `configs/` (base is shared, not a phone)."""
    if not configs_root.is_dir():
        return {}
    return {
        path.name: path
        for path in sorted(configs_root.iterdir())
        if path.is_dir() and path.name != "base"
    }


def detect_adb_device(explicit_serial: str | None) -> str | None:
    if explicit_serial:
        return explicit_serial
    out = subprocess.check_output(["adb", "devices"], text=True)
    for line in out.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device" and not parts[0].startswith("emulator-"):
            return parts[0]
    return None


def verify_apk(apk_path: Path) -> None:
    """Verify APK zip integrity and APK Signature Scheme v2/v3 via apksigner."""
    import zipfile

    with zipfile.ZipFile(apk_path, "r") as zf:
        bad = zf.testzip()
        if bad is not None:
            raise RuntimeError(f"Corrupt zip entry in {apk_path}: {bad}")
    sdk = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "Android/Sdk")))
    bt_dirs = sorted((sdk / "build-tools").glob("*")) if (sdk / "build-tools").exists() else []
    if bt_dirs:
        apksigner = bt_dirs[-1] / "apksigner"
        if apksigner.exists():
            subprocess.run([str(apksigner), "verify", str(apk_path)], check=True)


def resolve_whatsapp_key(
    phone: str,
    data: dict[str, object],
    key_envs: dict[str, str],
) -> tuple[str | None, str]:
    """Returns (key, env name) or (None, '') when the phone has no configured key."""
    device = data.get("device", {})
    device = device if isinstance(device, dict) else {}
    explicit_env = str(device.get("whatsapp_key_env", "")).strip()
    folder = str(device.get("folder", "")).strip()
    candidates = [explicit_env] if explicit_env else []
    candidates += [
        f"{KEY_ENV_PREFIX}{folder}" if folder else "",
        f"{KEY_ENV_PREFIX}{phone}",
    ]
    for env_name in candidates:
        if env_name and env_name in key_envs:
            return key_envs[env_name], env_name
    return None, ""


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Build per-phone release APKs from config.<phone>.local.toml profiles.",
    )
    parser.add_argument("phones", nargs="*", help="Phone profile names to build (default: all discovered)")
    parser.add_argument(
        "--credentials-file",
        type=Path,
        default=Path.home() / ".credentials",
        help="Optional env file to load WHATSAPP_64DIGI_* variables from (default: ~/.credentials)",
    )
    parser.add_argument(
        "--push-downloads",
        action="store_true",
        help="Push built APKs to /sdcard/Download/ on the connected ADB phone",
    )
    parser.add_argument(
        "--install",
        default=None,
        metavar="PHONE",
        help="Also adb install -r the APK of this phone profile on the connected device",
    )
    parser.add_argument("--adb-serial", default=None, help="Optional ADB device serial")
    args = parser.parse_args()

    repo_root = SCRIPT_DIR.parent
    configs_root = repo_root / "configs"
    phone_dirs = discover_phone_dirs(configs_root)
    # The layered `configs/` layout wins when present; the single-file layout
    # (config.<phone>.local.toml) keeps working for existing checkouts.
    configs: dict[str, Path] = phone_dirs or discover_phone_configs(repo_root)
    if not configs:
        print(
            "No phone profiles found. Run `mise run config-phones` first.",
            file=sys.stderr,
        )
        return 1

    selected = [p.lower() for p in args.phones] or list(configs)
    unknown = [p for p in selected if p not in configs]
    if unknown:
        print(
            f"Unknown phone profile(s): {', '.join(unknown)}. Available: {', '.join(configs)}",
            file=sys.stderr,
        )
        return 1

    key_envs = load_whatsapp_key_envs(args.credentials_file)
    version = parse_config.read_pubspec_version(repo_root)
    dist_dir = repo_root / "dist-local"
    dist_dir.mkdir(parents=True, exist_ok=True)
    apk_src = (
        repo_root
        / "android"
        / "build"
        / "app"
        / "outputs"
        / "flutter-apk"
        / "app-arm64-v8a-release.apk"
    )

    adb_serial = detect_adb_device(args.adb_serial) if (args.push_downloads or args.install) else None
    if (args.push_downloads or args.install) and not adb_serial:
        print("WARNING: ADB action requested, but no physical ADB device is connected.", file=sys.stderr)

    built_apks: list[Path] = []
    try:
        for phone in selected:
            layered = phone in phone_dirs
            config_path = configs[phone]
            data = parse_config.load_config(
                Path() if layered else config_path,
                phone,
                configs_dir=configs_root if layered else None,
            )
            wa_key, key_env_name = resolve_whatsapp_key(phone, data, key_envs)
            source_label = f"{configs_root.name}/{phone}/" if layered else config_path.name
            print(f"==> Building v{version} release APK for '{phone}' from {source_label}...")
            if wa_key:
                print(f"    WhatsApp delta key: from {key_env_name}")
            else:
                print(
                    "    WARNING: no WHATSAPP_64DIGI_* key for this phone; "
                    "WhatsApp deltas stay disabled until a key is set.",
                    file=sys.stderr,
                )

            env = os.environ.copy()
            if wa_key:
                env["UBACK_WHATSAPP_KEY_OVERRIDE"] = wa_key
            else:
                env.pop("UBACK_WHATSAPP_KEY_OVERRIDE", None)
            subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT_DIR / "parse_config.py"),
                    *(
                        ["--configs", str(configs_root), "--profile", phone]
                        if layered
                        else ["--config", str(config_path)]
                    ),
                ],
                cwd=repo_root,
                env=env,
                check=True,
            )
            defines_path = repo_root / "android" / "dart_defines.json"
            defines = (
                json.loads(defines_path.read_text(encoding="utf-8"))
                if defines_path.exists()
                else {}
            )
            if str(defines.get("UBACK_ENABLE_RCLONE", "")).lower() == "true":
                # Gradle project property read by app/build.gradle.kts.
                env["ORG_GRADLE_PROJECT_ubackEnableRclone"] = "true"
            if str(defines.get("UBACK_ENABLE_ROOT_SERVICE", "")).lower() == "true":
                env["ORG_GRADLE_PROJECT_ubackEnableRootService"] = "true"
            subprocess.run(
                [
                    "flutter",
                    "build",
                    "apk",
                    "--release",
                    "--split-per-abi",
                    "--target-platform=android-arm64",
                    "--dart-define-from-file=dart_defines.json",
                ],
                cwd=repo_root / "android",
                env=env,
                check=True,
            )
            out_apk = dist_dir / f"uback-v{version}-{phone}.apk"
            shutil.copy2(apk_src, out_apk)
            verify_apk(out_apk)
            built_apks.append(out_apk)
            print(f"Saved & verified {out_apk} ({out_apk.stat().st_size / (1024 * 1024):.1f} MB)")

            if adb_serial and args.push_downloads:
                remote = f"/sdcard/Download/{out_apk.name}"
                subprocess.run(["adb", "-s", adb_serial, "push", str(out_apk), remote], check=True)
                print(f"Pushed to phone: {remote}")

            if adb_serial and args.install and args.install.strip().lower() == phone:
                print(f"==> Installing {out_apk.name} onto {adb_serial}...")
                subprocess.run(["adb", "-s", adb_serial, "install", "-r", str(out_apk)], check=True)
                print(f"Installed {out_apk.name} on {adb_serial}")
    finally:
        # Restore clean default dart_defines.json without any device-specific WhatsApp key override
        subprocess.run([sys.executable, str(SCRIPT_DIR / "parse_config.py")], cwd=repo_root, check=False)

    print(f"==> Built {len(built_apks)} per-phone APK(s) in {dist_dir}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
