# Data-driven source catalog

Status: in progress. This document is the plan; implementation lands in phases.

## Why

Every backup source is currently a `BridgeMediaSource` constructor call plus a
hard-coded classifier branch. The same catalog is repeated in several places
that must agree:

- `android/lib/core/backup/builtin_media_sources.dart` (UI tree)
- `defaultEnabledMediaSourceIds` (`media_source.dart`)
- `MediaSourceClassifier.BUILTIN_FILE_SOURCE_IDS`, `READ_ONLY_SOURCE_IDS`,
  `DELTA_SOURCE_IDS`, `SNAPSHOT_SOURCE_IDS`, `DEFAULT_RULES`, `directScanRoots()`
- the `classifyWhatsAppFamily` / `classifyTelegram` functions

Adding one folder means touching several of them. The goal is one catalog
consumed by Dart and Kotlin, with behavior expressed as parameters instead of
subclasses and `if`s.

## Model

**Provider** = a node in the source tree:

```toml
[[sources.providers]]
id = "whatsapp.received.images"   # required, stable forever
type = "folder"                  # required
parent = "whatsapp.received"      # optional, builds the tree
name = "Images"                  # optional, defaults to id
paths = ["..."]                  # type-specific
destination = "whatsapp/received/images"  # optional, defaults to id with dots -> slashes
media_types = ["image"]          # optional filter
include = []                     # optional filter
enabled_by_default = false       # optional
# anything else is an optional override of the type default
```

There is no `children` key: `parent` references build the tree, at any depth.
Any provider may be a parent; groups are just providers whose type does nothing.

**Type** = an archetype with defaults and a settings schema:

| Type | Behavior | Settings key |
| :--- | :--- | :--- |
| `group` | visual only | - |
| `media` | MediaStore query | `media` |
| `folder` | filesystem walk | `folder` |
| `root` | `extends = "folder"`, root access | `folder` |
| `whatsappdatabase` | `.crypt15` SQLite full copy | `whatsapp` |
| `whatsappdatabasedelta` | decrypt + incremental export + watermarks | `whatsapp` |
| `telegramdatabase` | TDLib sync | `telegram` |
| `contacts` | contacts provider | `contacts` |
| `sms` | SMS provider | `sms` |
| `calllogs` | call log provider | `calllogs` |

A new type is justified only when the pipeline or its settings differ, never
because a path differs. `whatsappdatabase` vs `whatsappdatabasedelta` differ
(plain copy vs decrypt/watermark/verify); WhatsApp vs WhatsApp Business do not
(same type, different `paths`/`scope`).

Messages are not composite types: the WhatsApp and Telegram trees are declared
as ordinary children (`folder`, `whatsappdatabase`, ...) under `group` nodes.

## Access

Access is a property of the location, not of the source class:

1. `media` - MediaStore through `ContentResolver` (`READ_MEDIA_*`).
2. `folder` - direct filesystem walk (`MANAGE_EXTERNAL_STORAGE` outside app dirs).
3. `root` - `su`, optionally staged into app cache.
4. provider exporters - contacts/SMS/call log content providers.

The same file can be found by MediaStore and by the filesystem walk; paths are
deduplicated (`seenPaths`). `access` is only set on a provider when its path is
special (root).

## Delete policy

`delete = "verified" | "never" | "temp"`, carried by the spec:

- `verified`: delete locally only after remote SHA-256 read-back passed.
- `never`: chat databases and other read-only sources.
- `temp`: generated or staged files (deltas, snapshots, root staging).

The strict deletion gate stays. A source's policy is data, but it is enforced
in one place (`MediaCleaner` / the service), not in the catalog.

## Export / formatter / variants

```toml
[sources.types.folder.export]
formatter = "date"       # date | mirror | snapshot | flat | template

[[sources.providers]]
id = "mail.proton"
type = "folder"
name = "Proton Mail"
paths = ["/data/data/ch.protonmail.android/files"]
destination = "mail/proton"
[sources.providers.export]
template = "{destination}/{relpath}"

[[sources.providers.variants]]
name = "rclone"
engine = "rclone"
formatter = "template"
template = "{destination}/{relpath}"
```

Placeholders: `{destination}`, `{relpath}`, `{source_id}`, `{name}`, `{ext}`,
`{kind}`, `{yyyy}`, `{MM}`, `{dd}`, `{stamp}`.

This replaces the hard-coded `YYYY/MM` (`BackupForegroundService.kt`), the
snapshot/mirror split (`RootStaging.sourceDir`, `BackupRunners.kt`) and the
per-job `engine` choice.

## Settings

Settings are addressed by key, not by node, so declaring Telegram twice does
not duplicate the API key:

```toml
[sources.settings.telegram]
api_id = { editable = true }
api_hash = { secret = true, editable = true }
phone_number = { editable = true }
```

Resolution for every value: **type default -> `[sources.settings.<key>]` ->
runtime user value**. The settings page renders one card per key, with fields
from the type schema. A provider only gets its own card when it explicitly
overrides the key (`settings = "telegram-work"`).

Secrets are never stored in config files: the file marks them
`secret = true` and the value lives in `FlutterSecureStorage`.

## Config layering

```text
assets/sources.json              shipped, read-only, updated with the app
files/config.d/00-base.toml       hand-edited, merged in lexical order
files/config.d/10-whatsapp.toml
files/config.d/20-telegram.toml
files/config.d/90-device.toml
files/config.d/99-overrides.toml  written by the app
```

Merge rules:

1. Lexical file order; later wins.
2. Tables merge by key: providers by `id`, settings by key, types by name.
3. Scalars: later wins.
4. Lists (`paths`, `include`, `media_types`): replaced, never appended.
5. Removing an inherited entry uses `enabled = false`, not absence.
6. Duplicate `id` inside one file is an error; across files it is an override.
7. Same stem in two formats (`x.toml` + `x.json`) is an error.

The shipped catalog is never copied to the device: a stale copy would mask app
updates. Only `99-overrides.toml` is created, and only when the user changes
something.

## Import / export

Export (settings page or the `ubackconfig` provider) produces one JSON:

- non-secret config fully expanded, secrets replaced by `"keystore"` markers;
- deterministic ordering, so an unchanged config is byte-identical;
- `schema_version` and generator metadata.

Import accepts: one JSON/TOML, a list of JSON/TOML files, a folder, or a zip
containing any of those. All inputs go through the same merge pipeline as
`config.d/`, are parsed completely before anything is applied, show a diff
preview, and write only to `99-overrides.toml`. Zip entries are checked for
path traversal, bombs and junk files. Plaintext secrets in an imported file are
rejected.

## Self-export providers

- `ubackconfig` - one generated `uback.json`, stable path, overwrite.
- `ubacklogs` - persisted run logs, mirror layout with retention; requires a
  file sink behind `UbackLog` and redaction of secrets before writing.

Both upload through the normal verified transfer path.

## NAS layout compatibility

Nothing existing moves. The current remote layout stays:

```text
{basePath}/{device}/.uback/state.json
{basePath}/{device}/{sourceFolder}/...
```

New generated files go under the same `.uback` folder:

```text
{basePath}/{device}/.uback/config/uback.json
{basePath}/{device}/.uback/logs/...
```

Source ids and destinations are frozen: they are persisted in selections,
schedule jobs, delta watermarks and crop-mode remote matching.

## Phases

0. **Characterization tests.** Kotlin classifier table tests and a golden test
   pinning the current id sets, rules and scan roots; Dart golden test of the
   built-in tree. No behavior change.
1. **Catalog.** One `sources.json` generated by `parse_config.py`, consumed by
   Dart and Kotlin. `[sources]` stays a patch over it (`mode = "extend"`).
2. **Classifier.** `classify` becomes one ordered rule pass over specs;
   WhatsApp/Telegram functions and string-keyed sets disappear.
3. **Policy consumers.** Discovery, the service and the cleaner read
   `delete`/`layout` from the spec.
4. **Runtime config.** `config.d/` loading and merging, settings page schema,
   import/export, `ubackconfig` and `ubacklogs` providers.
5. **Verification.** `mise run analyze`, `mise run coverage`,
   `mise run test-e2e`, `mise run screenshots`, `mise run secrets`.

Each phase must pass the previous phase's golden tests before it merges.

## Progress

- Phase 0: done. `MediaSourceClassifierTest` pins the id sets and the
  classification table; `SourceCatalogTest` pins the scan roots and catalog
  invariants; `source_catalog_golden_test.dart` pins every built-in leaf id and
  remote destination on the Dart side.
- Phase 1 (partial): `SourceCatalog` is the Kotlin single source of truth for
  ids, delete policy, exporter, folder rules and scan roots. The shared
  cross-language `sources.json` catalog is still pending.
- Phase 2 (partial): chat classification (WhatsApp family and Telegram) is
  driven by catalog data instead of hard-coded branches.
- Phase 3 (partial): discovery reads the delete policy from the catalog.
- Config layering: `ConfigBundle` (Dart) merges TOML/JSON documents with the
  documented precedence and rejects duplicate ids inside one document;
  `SourceConfig` types the merged `[sources]` section; `SourceConfigStore`
  reads `config.d/*.toml|*.json`, skips broken files with warnings, previews
  imports (added/updated/disabled providers, settings changes) and writes
  `99-overrides.json` atomically. `parse_config.py` normalizes
  `[[sources.providers]]` into `UBACK_SOURCE_TREE` and rejects duplicate ids,
  unknown types and path-less folder providers. The store is not wired into
  the app UI or the backup pipeline yet, and the settings-page schema is
  pending.
- E2E: `integration_test/source_tree_e2e_test.dart` covers classification
  counts, leaf toggles and the custom-folder lifecycle without running a
  backup; `scripts/e2e_emulator.sh` runs it before the full backup E2E. The
  harness reinstalls the app before every reset because `flutter test`
  uninstalls it on exit (a `pm clear`/grant against a missing package made the
  full run launch without media access). Both suites pass on the emulator.
- Verification: `flutter analyze` (only two pre-existing generated
  localization deprecations), coverage 86.5% (>= 80%), and `gitleaks` clean.
- Layered configs: `mise run config-phones-layered` writes gitignored
  `configs/base/` + `configs/<phone>/` (0600) and `parse_config.py --configs`
  merges them in lexical order; `build_device_apks.py` discovers the layered
  layout automatically. The generated tree round-trips exactly to each phone's
  standalone config.

## Risks


- **Id or destination drift** - re-uploads files or breaks crop matching.
  Mitigated by the Phase 0 golden test.
- **Lost read-only semantics** - the generalization must keep the deletion
  gate test that databases are never deleted.
- **Config sprawl** - the catalog stays shipped and patchable; users are not
  required to declare built-ins.
- **Zip import** - traversal, bombs, partial application. Mitigated by caps,
  full parse before apply, and an atomic write of the overrides file.
