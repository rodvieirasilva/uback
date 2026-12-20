package uback.rodvieirasilva.github.io.schedule

import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.UbackLog
import uback.rodvieirasilva.github.io.backup.BackupForegroundService
import uback.rodvieirasilva.github.io.backup.BackupItemPayload
import uback.rodvieirasilva.github.io.backup.BackupJobRequest
import uback.rodvieirasilva.github.io.backup.BackupSessionBus
import uback.rodvieirasilva.github.io.backup.SnapshotRetention
import uback.rodvieirasilva.github.io.discovery.DiscoveredMediaItem
import uback.rodvieirasilva.github.io.discovery.MediaDiscovery
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.transfer.RcloneArgs
import uback.rodvieirasilva.github.io.transfer.RcloneRun

/**
 * Periodic entry point for automated backups: loads the sealed config, applies the
 * network/home/battery gates, discovers media oldest-first, then hands the existing
 * [BackupForegroundService] a [BackupJobRequest] (copy mode only).
 */
class BackupSchedulerWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val config = ScheduleConfigStore.load(applicationContext)
        if (config == null) {
            UbackLog.w("UBack", "scheduled run skipped: no sealed config")
            if (ScheduleConfigStore.hasConfig(applicationContext)) {
                // Key invalidated or data restored elsewhere: stop retrying until reconfigured.
                ScheduleConfigStore.clear(applicationContext)
                ScheduleWork.cancel(applicationContext)
                ScheduleNotifications.notifyReconfigure(applicationContext)
            }
            return Result.success()
        }
        val scheduleId = inputData.getString(ScheduleWork.KEY_SCHEDULE_ID) ?: ScheduleWork.NOW_ID
        val isGallery = scheduleId == ScheduleWork.GALLERY_ID
        // A one-off "Run now" executes the entry (or the current config) immediately.
        val runNow = inputData.getBoolean(ScheduleWork.KEY_RUN_NOW, scheduleId == ScheduleWork.NOW_ID)
        // Gallery mirroring and an explicit "Run now" are independent from the
        // "scheduled backups" master switch.
        if (!config.enabled && !isGallery && !runNow) {
            UbackLog.w("UBack", "scheduled run skipped: schedule disabled (id=$scheduleId)")
            return Result.success()
        }

        if (!config.isConfigured) {
            ScheduleWork.cancel(applicationContext)
            ScheduleNotifications.notifyReconfigure(applicationContext)
            return Result.failure()
        }
        val scheduleEntry = config.schedules.firstOrNull { it.id == scheduleId }
        // Per-window overrides win; 0 means unlimited (a first Maildir pass can take days).
        val batchLimit = scheduleEntry?.batchLimit ?: config.batchLimit
        val maxRunMinutes = scheduleEntry?.maxRunMinutes ?: config.maxRunMinutes
        val mode = scheduleEntry?.mode ?: config.mode.takeIf { it == "crop" } ?: "copy"
        val effectiveBatchLimit = batchLimit.takeIf { it > 0 } ?: Int.MAX_VALUE
        // Root-backed transfer inside the root process (AIDL): no staging copy.
        // Detected at runtime: the TOML flag plus an actual su grant - a normal
        // unrooted phone just falls back to smbj.
        val rootRequested = scheduleEntry?.engine == "rootservice"
        val suGranted = if (rootRequested) {
            runCatching { Shell.getShell().isRoot }.getOrDefault(false)
        } else {
            false
        }
        val useRootService = rootRequested && config.rootServiceEnabled && suGranted
        if (rootRequested && !useRootService) {
            UbackLog.w("UBack", "root service requested but unavailable; falling back to smbj")
        }
        // Optional rclone engine: available when the binary actually ships.
        // Falls back to smbj otherwise.
        val rcloneBinary = config.rclonePath.ifBlank {
            "${applicationContext.applicationInfo.nativeLibraryDir}/librclone.so"
        }
        val engine = RcloneArgs.resolveEngine(
            jobEngine = scheduleEntry?.engine,
            rcloneEnabled = config.rcloneEnabled,
            binaryAvailable = java.io.File(rcloneBinary).exists(),
        )
        if (scheduleEntry?.engine == RcloneArgs.ENGINE_RCLONE && engine != RcloneArgs.ENGINE_RCLONE) {
            UbackLog.w("UBack", "rclone requested but unavailable; falling back to smbj")
        }
        val rclone = if (engine == RcloneArgs.ENGINE_RCLONE) {
            RcloneRun(
                binary = rcloneBinary,
                root = RcloneArgs.useRoot(scheduleEntry?.rcloneRoot, config.rcloneRoot),
                verify = scheduleEntry?.rcloneVerify ?: config.rcloneVerify,
                globalArgs = config.rcloneArgs,
                jobArgs = scheduleEntry?.rcloneArgs ?: emptyList(),
            )
        } else {
            null
        }
        fun rescheduleNext() {
            if (runNow || isGallery) return
            if (scheduleEntry != null && scheduleEntry.enabled) {
                ScheduleWork.enqueueNext(applicationContext, config, scheduleEntry)
            }
        }

        try {
            val decision = withContext(Dispatchers.IO) {
                ScheduleDecisionEngine.decide(
                    ScheduleDecisionInput(
                        wifiConnected = NetworkGate.isWifiConnected(applicationContext),
                        wifiOnly = config.wifiOnly,
                        nasReachable = HomeNetworkProbe.canReach(config.host, config.port),
                        batteryPercent = BatteryGate.batteryPercent(applicationContext),
                        charging = BatteryGate.isCharging(applicationContext),
                        chargingOnly = config.chargingOnly,
                        batteryFloorPercent = config.batteryFloorPercent,
                        backupRunning = BackupSessionBus.isRunning.get(),
                        // Unreadable SSID (no location permission) = unknown, never a skip.
                        homeSsidMatched = config.homeSsid
                            ?.takeIf { it.isNotBlank() }
                            ?.let { wanted ->
                                HomeNetworkProbe.currentSsid(applicationContext)
                                    ?.let { it == wanted }
                            },
                    ),
                )
            }
            if (decision != ScheduleDecision.RUN) {
                UbackLog.w("UBack", "scheduled run skipped: $decision")
                return Result.success()
            }

            // One scheduled run at a time: the claim also serializes discovery and
            // root staging, so two windows can never overlap on a long first pass.
            if (!BackupSessionBus.tryClaimRun()) {
                UbackLog.w("UBack", "scheduled run skipped: another run is active")
                return Result.success()
            }
            var handedOff = false
            try {
                return runCatching {
                    setForeground(ScheduleNotifications.foregroundInfo(applicationContext))
                    val items = withContext(Dispatchers.IO) {
                        // The saved selection bound to this window wins over the
                        // ids snapshotted when the schedule was saved, so edits
                        // to a selection apply to the next run.
                        val selectionSources = scheduleEntry?.selectionId
                            ?.takeIf { it.isNotBlank() }
                            ?.let { id ->
                                AppPreferences(applicationContext).load().savedSelections
                                    .firstOrNull { it.id == id }
                                    ?.sourceIds
                            }
                        val enabledSources = when {
                            isGallery -> config.gallerySourceIds
                            !selectionSources.isNullOrEmpty() -> selectionSources
                            scheduleEntry?.sourceIds?.isNotEmpty() == true -> scheduleEntry.sourceIds
                            else -> config.enabledSourceIds
                        }
                        val discovered = MediaDiscovery.discover(
                            context = applicationContext,
                            enabledSources = enabledSources,
                            customFolders = config.customFolders,
                            perSourceLimit = effectiveBatchLimit,
                            whatsappKey = config.whatsappKey,
                            // rclone-root / root service read the original paths: no staging copy.
                            rootStaging = !useRootService && rclone?.root != true,
                        )
                        val recentDays = if (isGallery) 0 else scheduleEntry?.recentDays ?: 0
                        val cutoffMs = if (recentDays > 0) {
                            System.currentTimeMillis() - recentDays * 86_400_000L
                        } else {
                            0L
                        }
                        discovered
                            .filter { cutoffMs == 0L || it.createdAtMs >= cutoffMs }
                            .sortedBy { it.createdAtMs }
                            .take(effectiveBatchLimit)
                    }
                    if (items.isEmpty()) return@runCatching Result.success()

                    BackupSessionBus.pendingRequest = BackupJobRequest(
                        smbConfig = config.toSmbConfig(),
                        mode = mode,
                        deviceFolder = config.deviceFolder,
                        items = items.map { it.toPayload() },
                        destinationType = config.destinationType,
                        s3Config = if (config.destinationType == "s3") config.toS3Config() else null,
                        trigger = if (isGallery) "gallery_sync" else "scheduled",
                        maxRunMinutes = maxRunMinutes,
                        retention = config.retention,
                        retentionOverrides = SnapshotRetention.overrides(config.customFolders),
                        claimedSlot = true,
                        rclone = rclone,
                        useRootService = useRootService,
                    )
                    ContextCompat.startForegroundService(
                        applicationContext,
                        android.content.Intent(
                            applicationContext,
                            BackupForegroundService::class.java,
                        ).apply { action = BackupForegroundService.ACTION_START },
                    )
                    handedOff = true
                    awaitRunOutcome(maxRunMinutes)
                    Result.success()
                }.getOrElse {
                    ScheduleNotifications.notifyRetry(applicationContext)
                    Result.retry()
                }
            } finally {
                if (!handedOff) {
                    BackupSessionBus.pendingRequest = null
                    BackupSessionBus.releaseRun()
                }
            }
        } finally {
            rescheduleNext()
        }
    }

    /** Keeps the worker alive (bounded) while the foreground service transfers. */
    private suspend fun awaitRunOutcome(maxRunMinutes: Int) {
        val timeoutMs = maxRunMinutes.coerceAtLeast(1) * 60_000L
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        delay(2_000L)
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!BackupSessionBus.isRunning.get()) return
            delay(2_000L)
        }
    }

    private fun DiscoveredMediaItem.toPayload(): BackupItemPayload = BackupItemPayload(
        id = id,
        contentUri = contentUri,
        fileName = fileName,
        localPath = localPath,
        sourceFolder = sourceFolder,
        sizeBytes = sizeBytes,
        createdAtMs = createdAtMs,
        isSnapshot = isSnapshot,
        isReadOnly = isReadOnly,
        deltaScope = deltaScope,
        deltaMaxRowId = deltaMaxRowId,
    )
}
