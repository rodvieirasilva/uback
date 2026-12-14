# UBack Release Process

Follow this checklist whenever cutting a new version of UBack for Android.

## 1. Bump the Version
Update `UBACK_VERSION` in [android/gradle.properties](../android/gradle.properties) using plain Semantic Versioning (the numeric Android `versionCode` is derived automatically from `major.minor.patch` in `build.gradle.kts`):
```properties
UBACK_VERSION=1.2.2
```
- The version label displayed in the app UI strips any `+N` suffix and injects the build date and short Git SHA via [scripts/parse_config.py](../scripts/parse_config.py).

## 2. Run Full Verification Suite
```bash
mise run analyze
mise run coverage
mise run test-e2e
mise run test-scripts
mise run secrets
```
All checks, JVM unit tests, the instrumented emulator E2E (real SMB2 SHA-256 read-back verification and the deletion gate) and the secret scan must pass with zero errors.

## 3. Refresh App Screenshots ("Prints")
Regenerate the Dark and Light screenshots in `docs/screenshots/` using clean demo NAS settings (never your private `config.toml` credentials):
```bash
mise run screenshots
```
This updates:
- `docs/screenshots/home-dark.png`
- `docs/screenshots/home-light.png`
- `docs/screenshots/settings-dark.png`
- `docs/screenshots/settings-light.png`

Inspect them and verify the new version label appears cleanly in both themes.

## 4. Commit Release Changes
```bash
git status
# Double-check config.toml, configs/ and the native defaults asset are NOT staged
git add android/gradle.properties docs/screenshots/
git commit -m "Release v1.1.0"
git push
```

## 5. Build & Deploy to a Physical Device (Wireless ADB)
Ensure your local gitignored `config.toml` (or `configs/`) has your NAS defaults, then build and install the release APK:
```bash
mise run deploy-release
```

## 6. Tag & Publish GitHub Release (Automated via Release CI)
Pushing a matching `vX.Y.Z` tag triggers [.github/workflows/release.yml](../.github/workflows/release.yml), which verifies the tag against `UBACK_VERSION`, runs `analyze` + `coverage`, builds a clean release APK with zero baked secrets, generates a `.sha256` checksum and publishes the GitHub Release:
```bash
git tag -a v1.1.0 -m "UBack v1.1.0"
git push origin v1.1.0
gh run watch
```
> **Security Reminder**: Never commit `config.toml`, `configs/` or `android/src/main/assets/uback-defaults.json`. Release CI explicitly fails if any of them exists in the checkout so public release APKs never contain personal credentials.
