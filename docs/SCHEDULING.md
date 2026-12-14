# Scheduled Backups & Gallery Auto-Sync

> **Status note:** this document is a design record from the Flutter era. The Kotlin scheduling engine (`ScheduleConfig`, `ScheduleWork`, `BackupSchedulerWorker`) is still in the app, but the native Settings screen does not expose the Automation UI yet (tracked in `docs/MIGRATION_TO_KOTLIN.md`).


Design plan for (1) recurrent backups that run without the user opening the app and
(2) background gallery sync that only runs on Wi-Fi on the home network with minimal battery use.

## Architecture

**WorkManager, not AlarmManager.** `AlarmManager` gives no constraint support, no
retry/backoff, no survival across reboots (without extra receivers), and inexact alarms
are deferred in Doze. WorkManager uses `JobScheduler`, persists work in its own DB,
reschedules after reboot, and enforces `NetworkType.UNMETERED` before the process starts.
Exact alarms would also require `SCHEDULE_EXACT_ALARM` and still not guarantee execution.

```
One one-time WorkRequest per enabled schedule window (tag "uback_scheduled_backup")
  └─ BackupSchedulerWorker : CoroutineWorker
       1. ScheduleConfigStore.load()        (Keystore-sealed config)
       2. NetworkGate.canRun()              (Wi-Fi transport + NAS probe)
       3. BatteryGate.canRun()              (floor / charging)
       4. setForeground(ForegroundInfo, FOREGROUND_SERVICE_TYPE_DATA_SYNC)
       5. MediaDiscovery.discover(...)      -> global oldest-first list
       6. BackupJobRequest(mode = copy)      -> BackupSessionBus.pendingRequest
       7. ContextCompat.startForegroundService(ACTION_START)
       8. await run outcome (bounded)        -> Result.success / retry / failure
       9. enqueue the next occurrence of this schedule
```

**Starting the existing `BackupForegroundService`.** The worker must promote itself with
`setForeground()` *before* calling `startForegroundService`: on Android 12+ an app in the
background cannot start an FGS, but WorkManager runs inside a `JobService` and handles the
promotion; once the app owns a foreground service it may start another. The service keeps
`START_NOT_STICKY` (it is never restarted by the system after a kill) because the **worker
is the durable scheduler**, not the service. On Android 14 the `dataSync` FGS type must be
declared (already is) and have a valid use case; on Android 15+ `dataSync` is capped at
6 hours per 24 hours, so runs are time-boxed (see Battery).

Trade-off: two notifications while running (worker + service progress). The worker uses a
minimal silent notification in the same channel group; the service notification remains the
one with Pause/Stop actions. Alternative (rejected): running the transfer directly in a
long-running worker, which would duplicate progress, pause/resume, and verification logic.

**Worker details.** `BackupJobRequest` is built exactly as `MainActivity.startBackup` does:
`mode = "copy"`, destination from the sealed config, items mapped from
`DiscoveredMediaItem` (`MediaDiscovery` already sorts globally oldest-first and accepts
`perSourceLimit`). If `BackupSessionBus.isRunning` is true the worker returns success.
WorkManager input data carries only `{"trigger":"scheduled"}`, never credentials (input
data is persisted in the WorkManager DB).

## Secure config handoff

Dart owns the settings today (`AppSettingsRepository` → SharedPreferences + 
FlutterSecureStorage). The worker runs without a Flutter engine, so a MethodChannel call
from Dart writes a **Keystore-sealed** copy that Kotlin can decrypt later.

* Key: AndroidKeyStore, alias `uback_schedule_config_v1`, AES-256-GCM,
  `setUserAuthenticationRequired(false)`, random IV per write.
* Storage: SharedPreferences file `uback_schedule_config`, key `sealed` =
  base64(`iv || ciphertext`). AAD = `"uback.schedule.v1:" + packageName`.
* Dart calls `scheduleSaveConfig(map)` / `scheduleClearConfig()` / `scheduleGetStatus()` /
  `scheduleRunNow()` on `uback/native`; only non-secret status is returned.
* If decryption fails (key invalidated, restored backup, copied app data), the worker
  disables the schedule and posts a "Reconfigure automation" notification.

Schema (`uback.schedule.v1`, JSON before encryption):

| Field | Type | Notes |
| --- | --- | --- |
| `schemaVersion` | int | 1 |
| `enabled` | bool | master toggle |
| `schedules` | object[] | `{id, days[1-7], hour, minute, enabled}`; each enabled entry enqueues its own WorkManager occurrence |
| `wifiOnly` | bool | default true |
| `chargingOnly` | bool | default false |
| `homeSsid` | string? | optional, only when location permission granted |
| `batteryFloorPercent` | int | default 20 |
| `maxRunMinutes` | int | default 30 |
| `batchLimit` | int | max items per run, default 200 |
| `galleryAutoSync` | bool | independent gallery mirror toggle |
| `enabledSourceIds` | string[] | current Home selection for scheduled runs; resolved by Dart, Kotlin never duplicates the tree |
| `mode` | string | always `copy` for background |
| `destinationType` | string | `smb_nas` or `s3` |
| `host`, `port`, `share`, `basePath`, `domain` | mixed | destination |
| `username`, `password` | string | destination credentials |
| `whatsappKey` | string? | only if delta sources are selected |
| `deviceFolder` | string | resolved device folder |
| `savedAtMs` | long | for UI status |

Secrets are never logged, never placed in WorkManager input data, and never returned to Dart.

## Network gating

`ACCESS_NETWORK_STATE` is already in the manifest. Always require
`NetworkCapabilities.hasTransport(TRANSPORT_WIFI)` when `wifiOnly` is set (WorkManager's
`UNMETERED` also matches Ethernet, which is fine but not "Wi-Fi only").

| Home detection | Permission | Reliability | Verdict |
| --- | --- | --- | --- |
| SSID match (`WifiInfo.ssid`) | `ACCESS_FINE_LOCATION` + location services on Android 8.1–12; `NEARBY_WIFI_DEVICES` (neverForLocation) on 13+ | SSID is redacted without permission; spoofable by hotspot with same name | Optional hint only |
| BSSID / gateway MAC | same location family | stable but privacy-heavy | Rejected |
| TCP reachability probe to NAS | none beyond INTERNET | proves the backup can actually work | **Recommended** |

Probe: `Socket().connect(InetSocketAddress(host, port), 1500)` (e.g. `192.0.2.10:445`) on a
background dispatcher, once per run, closed immediately. `homeSsid` is compared only when the
user enabled it and granted the permission. If the NAS is unreachable the worker returns
`Result.success`, not retry: the next periodic run tries again and retry would just burn the
backoff window. Cellular is never used for scheduled runs.

## Battery

| Control | Setting | Why |
| --- | --- | --- |
| Network constraint | `UNMETERED` | no cellular data |
| Battery constraint | `requiresBatteryNotLow()` | platform 15% floor |
| Charging | `requiresCharging()` only if user opts in | overnight runs |
| App battery floor | skip when level < `batteryFloorPercent` and not charging | finer than 15% |
| Initial delay | 5 min | stagger from boot/maintenance windows |
| Periodic flex | 15 min flex | lets the system batch with other jobs |
| Backoff | `EXPONENTIAL`, 30 min base, 5 h max | transient NAS failures |
| Time cap | `maxRunMinutes` (soft deadline between items) | Android 15 dataSync 6 h/24 h |
| Batch cap | `batchLimit` items | short wake-ups; checkpoint resumes next run |

The worker adds no wake lock or Wi-Fi lock: `BackupForegroundService` already acquires
`PARTIAL_WAKE_LOCK` + `WIFI_MODE_FULL_LOW_LATENCY` and releases them in `finally`. Fifteen
minutes is the platform minimum for periodic jobs (`JobInfo` clamps shorter intervals).

## Gallery auto-sync

"Gallery" in this codebase means MediaStore-backed images/videos plus DCIM RAW:

| Preset | Source IDs |
| --- | --- |
| `gallery` | `camera.images`, `camera.videos`, `camera.raw`, `screenshots` |
| `gallery_chats` | gallery + WhatsApp/Telegram received/sent media + deltas |
| `current` | whatever is enabled on the Home screen now |
| `custom` | explicit list chosen in Settings |

**Incremental by construction.** Each run discovers candidates (per-source cap, global
oldest-first sort, batch limit) and the transfer path skips files already verified on the
destination (`SKIPPED_ALREADY_VERIFIED`, remote SHA-256 match). The O(1) checkpoint cursor
resumes interrupted queues, and WhatsApp/Telegram watermarks advance only after SMB
read-back verification, so a scheduled delta run never re-exports the same rows. A
MediaStore `DATE_ADDED > lastRun` shortcut can come later; the verification skip already
keeps runs cheap.

**Crop mode.** Background runs are always Copy: Crop would delete photos with nobody
watching. If the user later opts in, the strict deletion gate still applies (explicit
"allow deletion in background" toggle, `All files access`, deletion only after verified
transfer). The automation UI hides Crop by default and explains the requirement.

## UI

New `AUTOMATION` section in `android/lib/ui/settings_screen.dart`
(`_buildAutomationSection`), rendered in both panes:

* Enable scheduled backups (toggle)
* Frequency (15 min / 1 h / 6 h / 12 h / daily)
* Wi-Fi only (default on) · Charging only (default off)
* Home network SSID (optional, with permission note)
* Gallery auto-sync (toggle) + source summary ("Gallery · 4 sources · Copy")
* Battery floor slider (10–50 %)
* Status line from `state.json` / last worker result + **Run now**

New keys in `android/lib/core/testing/test_keys.dart`:
`automationSectionId`, `scheduleEnableId`, `scheduleIntervalId`, `scheduleWifiOnlyId`,
`scheduleChargingOnlyId`, `scheduleGallerySyncId`, `scheduleHomeSsidId`,
`scheduleBatteryFloorId`, `schedulePresetSummaryId`, `scheduleRunNowId`,
`scheduleStatusId` (plus `ValueKey` constants and `withTestId` wrappers).

Persistence in `AppSettingsRepository` (plain store, non-secret):
`uback_schedule_enabled`, `uback_schedule_interval_minutes`, `uback_schedule_wifi_only`,
`uback_schedule_charging_only`, `uback_schedule_home_ssid`,
`uback_schedule_gallery_sync`, `uback_schedule_preset`, `uback_schedule_battery_floor`.
Saving settings calls `scheduleSaveConfig` and (re)enqueues unique periodic work with
`ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE`.

## Failure handling and observability

* Transient (NAS unreachable, SMB connect failure): `Result.retry()` with exponential
  backoff; a notification "Scheduled backup will retry" on the automation channel.
* Permanent (sealed config invalid, missing media permission): `Result.failure()`, disable
  the schedule, notify "Reconfigure automation".
* Constraints unmet: WorkManager simply doesn't run; Settings reads `WorkInfo.state` and
  shows "Waiting for Wi-Fi".
* Completed runs: `RemoteStateSync.recordExecution` already writes `ExecutionSummary` and
  syncs `{basePath}/{device}/.uback/state.json`. Add an optional `trigger` field
  (`manual` / `scheduled` / `gallery_sync`, backward-compatible `optString`) so history
  distinguishes automatic runs. Completion notifications reuse the existing channel and
  respect `POST_NOTIFICATIONS`.

## Testing strategy

| Layer | What | How |
| --- | --- | --- |
| Dart unit | schedule model, repository round-trip, preset resolution | `InMemoryKeyValueStore`, `android/test/schedule_settings_test.dart` |
| Dart widget | Automation section: toggles, testIds, sealed save called | fake `NativeBackupBridge`, `settings_automation_test.dart` |
| Kotlin JVM | pure decision logic `ScheduleDecision` (wifi, probe, battery, charging, running) | plain JUnit, no Android deps |
| Kotlin probe | TCP reachability | local `ServerSocket(0)` |
| Kotlin instrumented | Keystore seal/unseal round-trip, wrong-AAD failure | `androidTest` on emulator (AndroidKeyStore needs a device) |
| E2E | full scheduled run | `scripts/e2e_emulator.sh` + `integration_test/app_e2e_test.dart` |

Deterministic triggering in E2E: add a debug-only `ScheduleDebugReceiver`
(`android/src/debug/AndroidManifest.xml`) that enqueues a `OneTimeWorkRequest`,
then `adb shell am broadcast -a uback.rodvieirasilva.github.io.RUN_SCHEDULE --es trigger
e2e`. Alternatives: tap `AppTestKeys.scheduleRunNow` in the integration test (same code
path) or use `WorkManagerTestInitHelper`. Inspect with `adb shell dumpsys jobscheduler |
grep uback`; force with `adb shell cmd jobscheduler run -f <pkg> <jobId>`.

Simulating network: the emulator's default network is often Ethernet, so the Wi-Fi gate
would block. Gate the E2E build with a debug-only `debugBypassNetworkGate` flag and test the
real gate with `adb shell svc wifi disable` (expect skip) then enable. Point the NAS host at
`10.0.2.2` (host loopback) where the E2E SMB server listens, so the probe succeeds without a
real home network.

## Phased implementation checklist

| Phase | Scope | Files |
| --- | --- | --- |
| 0 | Add WorkManager dependency | `android/build.gradle.kts` |
| 1 | Sealed config store + crypto | new `ScheduleConfigStore.kt`, `ScheduleConfig.kt`; instrumented test |
| 2 | MethodChannel API | `MainActivity.kt`, `native_bridge.dart`, `app_config.dart`, Dart model tests |
| 3 | Worker + gates + "Run now" | new `BackupSchedulerWorker.kt`, `NetworkGate.kt`, `HomeNetworkProbe.kt`, `BatteryGate.kt`, `ScheduleDecision.kt`; `MainActivity.kt` |
| 4 | Periodic scheduling + Settings UI | new `automation_section.dart`, `settings_screen.dart`, `test_keys.dart`, `settings_automation_test.dart` |
| 5 | Gallery preset + batch/time caps | `media_source.dart` (preset constants), `BackupJobRequest` soft deadline in `BackupForegroundService.kt`, `ScheduleConfigStore.kt` |
| 6 | Observability | `RemoteStateSync.kt` (`trigger` field), automation channel notifications, Settings status line |
| 7 | E2E + docs + screenshots | `scripts/e2e_emulator.sh`, `integration_test/app_e2e_test.dart`, `docs/`, `mise run screenshots` |

Every phase ends with `mise run analyze`, `mise run coverage`, and (from phase 3)
`mise run test-e2e`; `mise run secrets` before committing.

## Implementation status

Phases 0-6 are implemented:

* **Dart**: `ScheduleSettings` (`android/lib/core/config/schedule_settings.dart`), persistence in
  `AppSettingsRepository`, `ScheduleBridge` on `uback/native`, gallery presets in
  `android/lib/core/backup/media_source.dart`, and the Automation section
  (`android/lib/ui/widgets/automation_section.dart`, test IDs in `test_keys.dart`).
* **Kotlin**: `ScheduleConfig`, `ScheduleConfigStore` (AES-256-GCM via AndroidKeyStore),
  `ScheduleDecision` (pure), `NetworkGate`, `HomeNetworkProbe`, `BatteryGate`,
  `BackupSchedulerWorker`, `ScheduleWork` and the debug-only `ScheduleDebugReceiver`.
* **Observability**: `ExecutionSummary.trigger` (`manual` / `scheduled` / `gallery_sync`) and a
  `partial` status when the per-run soft deadline stops a batch (the checkpoint resumes next run).
* **Tests**: `android/test/schedule_settings_test.dart`, `android/test/settings_automation_test.dart`,
  `android/src/test/.../Schedule*Test.kt`, `HomeNetworkProbeTest.kt`, and the
  Keystore instrumented test `androidTest/.../ScheduleConfigStoreTest.kt`.
  `mise run test-scripts` also covers the config tree generator.

Phase 7 (E2E) currently covers the Automation UI in `integration_test/app_e2e_test.dart`; a full
background run can be triggered deterministically on a debug build with:

```bash
adb shell am broadcast -a uback.rodvieirasilva.github.io.RUN_SCHEDULE
```

