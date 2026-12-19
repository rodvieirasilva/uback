# Migrating UBack from Flutter to Kotlin

Status: started. The project directory is now `android/`; the app is still
Flutter until parity is reached, so the Flutter host lives at
`android/android/` for now.

## Goal

An Android-only, native Kotlin app (Jetpack Compose), so each platform can have
its own UBack. The Dart/Flutter layer is removed only at the end.

## Why this is staged and not a one-shot rewrite

The E2E suite is a Flutter integration test (`android/integration_test/`) that
drives the real app, the real foreground service and a real SMB server. Deleting
Dart first would delete the tests that prove the backup and deletion paths are
safe. The migration therefore ports the tests before it ports the app.

The project directory is `android/` and the Flutter host is `android/android/`.
The rename is done; deleting the Flutter layer remains the cutover step.

## Phases

0. **Freeze and characterize.** Keep the Flutter app green. The Kotlin unit
   suite and the source-catalog characterization tests pin today's ids,
   destinations and delete policy.
1. **Port the E2E harness.** Recreate the seeded SMB environment and the
   scenarios in a Kotlin-native suite (Espresso/UIAutomator or Maestro), keeping
   the same assertions: verified transfers, idempotent re-runs, crop cleanup,
   read-only sources untouched, snapshots/deltas landing in the expected
   remote layout. Do not delete the Flutter suite yet.
2. **Strangle the domain into Kotlin.** Move behavior behind the existing
   `uback/native` bridge, one slice per change, each with JVM tests:
   source catalog and config, planner/ordering, queue/checkpoint state,
   destination selection. The Dart layer becomes a thin UI over the bridge.
3. **Compose UI, screen by screen.** Home (sources, stats, start/pause), status,
   settings (destinations, connectors, automation, config I/O), selections.
   Each screen lands with widget tests and keeps the E2E passing.
4. **Cut over.** Delete the Dart layer and the Flutter tooling, move the Android
   host to the top level, rename `android/` to `android/`, update `mise.toml`,
   `scripts/`, README and docs. Keep `docs/SOURCES.md` as the source model.

## Non-negotiables carried through the migration

- The verified-transfer gate: upload to `.uback.tmp`, verify size + full
  SHA-256 read-back, then atomically rename.
- Strict deletion: never delete an unverified file, never delete read-only
  sources, never delete real Contacts/SMS/Call Logs.
- Source ids and remote destinations stay stable across every phase.
- Secrets stay in the platform keystore; config files only carry markers.
- Remote layout stays `{basePath}/{device}/...` and `.uback/` for state, config
  and logs.

## Where the current work helps

- `SourceCatalog` already makes the Kotlin side the single source of truth for
  ids, rules, scan roots and delete policy.
- Layered config (`configs/base` + `configs/<phone>`) and `config.d/` loading
  are format-agnostic (TOML/JSON), so they survive the UI rewrite.
- The E2E harness is already scripted and reproducible on an emulator.
