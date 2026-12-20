# Data-driven source catalog

Status: in progress. This document is the plan; implementation lands in phases.

## Why

Every backup source is currently a `BridgeMediaSource` constructor call plus a
hard-coded classifier branch. The same catalog is repeated in several places
that must agree:

- the Dart UI tree and its defaults (removed; kept in git history on the
  `refactor/source-catalog` branch)
- `MediaSourceClassifier.BUILTIN_FILE_SOURCE_IDS`, `READ_ONLY_SOURCE_IDS`,
  `DELTA_SOURCE_IDS`, `SNAPSHOT_SOURCE_IDS`, `DEFAULT_RULES`, `directScanRoots()`
- the `classifyWhatsAppFamily` / `classifyTelegram` functions

Adding one folder means touching several of them. The goal is one catalog
consumed by the app and the build tooling, with behavior expressed as parameters instead of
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
[[sources.defaults]]
type = "telegram"
api_id = { editable = true }
api_hash = { secret = true, editable = true }
phone_number = { editable = true }

[[sources.defaults]]
type = "whatsapp"
whatsapp_key_env = "WHATSAPP_64DIGI_<device>"   # or whatsapp_key = "<64 hex>"
```

Resolution for every value: **type default -> `[sources.defaults]` ->
runtime user value**. The settings page renders one card per key, with fields
from the type schema. A provider only gets its own card when it explicitly
overrides the key (`settings = "telegram-work"`).

Secrets are never stored in config files: the file marks them
`secret = true` and the value lives in Android Keystore (`settings/SecretStore.kt`).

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
   pinning the current id sets, rules and scan roots. No behavior change.
1. **Catalog.** One `sources.json` generated by `parse_config.py`, consumed by
   the app and the build tooling. `[sources]` stays a patch over it (`mode = "extend"`).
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
  invariants; `SourceTreeBuilderTest` pins the UI tree.
- Phase 1 (partial): `SourceCatalog` is the single source of truth for ids,
  delete policy, exporter, folder rules and scan roots. A shared
  cross-language `sources.json` is no longer needed now that Dart is gone.
- Phase 2 (partial): chat classification (WhatsApp family and Telegram) is
  driven by catalog data instead of hard-coded branches.
- Phase 3 (partial): discovery reads the delete policy from the catalog.
- Native app: Kotlin + Jetpack Compose UI (`ui/`), native settings
  (`settings/`), backup orchestration (`backup/`) and the existing engine.
  The instrumented E2E covers classification counts, oldest-first ordering and
  per-source caps, a real verified SMB transfer with SHA-256 read-back, the
  deletion gate, the Compose UI and schedule storage.
- Runtime config: `config.d/*.toml|*.json` is read on device (`config/Toml`,
  `ConfigMerge`, `SourceConfigFiles`, `SourceConfig`); providers shape the tree
  and the enabled set, `[sources.defaults]` supplies chat credentials, and the
  shipped defaults asset is the fallback.
- Config tooling: `parse_config.py` normalizes `[[sources.providers]]` into
  `UBACK_SOURCE_TREE`, rejects duplicate ids / unknown types / path-less folder
  providers and writes the gitignored native defaults asset.
  `mise run config-phones-layered` writes `configs/base/` + `configs/<phone>/`
  (0600) and `--configs` merges them in lexical order; the generated tree
  round-trips exactly to each phone's standalone config.
- Verification: `mise run analyze` clean, the domain coverage gate (>= 80%,
  `scripts/run_coverage.sh`) passes, full instrumented emulator E2E passing,
  `gitleaks` clean. Overall line coverage is lower because UI, services and
  device-bound classes are covered by the instrumented E2E; see
  docs/MIGRATION_TO_KOTLIN.md.

## Risks


- **Id or destination drift** - re-uploads files or breaks crop matching.
  Mitigated by the Phase 0 golden test.
- **Lost read-only semantics** - the generalization must keep the deletion
  gate test that databases are never deleted.
- **Config sprawl** - the catalog stays shipped and patchable; users are not
  required to declare built-ins.
- **Zip import** - traversal, bombs, partial application. Mitigated by caps,
  full parse before apply, and an atomic write of the overrides file.
