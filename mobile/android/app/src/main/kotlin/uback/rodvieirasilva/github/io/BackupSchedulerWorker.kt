package uback.rodvieirasilva.github.io

import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
        // Gallery mirroring is independent from the "scheduled backups" master switch.
        if (!config.enabled && !isGallery) return Result.success()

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
        // Optional rclone engine: TOML-only, build-gated. Falls back to smbj.
        val engine = RcloneArgs.resolveEngine(
            jobEngine = scheduleEntry?.engine,
            rcloneEnabled = config.rcloneEnabled,
            buildEnabled = BuildConfig.ENABLE_RCLONE,
        )
        if (scheduleEntry?.engine == RcloneArgs.ENGINE_RCLONE && engine != RcloneArgs.ENGINE_RCLONE) {
            UbackLog.w("UBack", "rclone requested but unavailable; falling back to smbj")
        }
        val rclone = if (engine == RcloneArgs.ENGINE_RCLONE) {
            RcloneRun(
                binary = config.rclonePath.ifBlank {
                    "${applicationContext.applicationInfo.nativeLibraryDir}/librclone.so"
                },
                root = RcloneArgs.useRoot(scheduleEntry?.rcloneRoot, config.rcloneRoot),
                verify = scheduleEntry?.rcloneVerify ?: config.rcloneVerify,
                globalArgs = config.rcloneArgs,
                jobArgs = scheduleEntry?.rcloneArgs ?: emptyList(),
            )
        } else {
            null
        }
        fun rescheduleNext() {
            if (scheduleId == ScheduleWork.NOW_ID || isGallery) return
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
                        homeSsidMatched = config.homeSsid
                            ?.takeIf { it.isNotBlank() }
                            ?.let { HomeNetworkProbe.currentSsid(applicationContext) == it },
                    ),
                )
            }
            if (decision != ScheduleDecision.RUN) return Result.success()

            // One scheduled run at a time: the claim also serializes discovery and
            // root staging, so two windows can never overlap on a long first pass.
            if (!BackupSessionBus.tryClaimRun()) return Result.success()
            var handedOff = false
            try {
                return runCatching {
                    setForeground(ScheduleNotifications.foregroundInfo(applicationContext))
                    val items = withContext(Dispatchers.IO) {
                        val enabledSources = when {
                            isGallery -> config.gallerySourceIds
                            scheduleEntry?.sourceIds?.isNotEmpty() == true -> scheduleEntry.sourceIds
                            else -> config.enabledSourceIds
                        }
                        val discovered = MediaDiscovery.discover(
                            context = applicationContext,
                            enabledSources = enabledSources,
                            customFolders = config.customFolders,
                            perSourceLimit = effectiveBatchLimit,
                            whatsappKey = config.whatsappKey,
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
                        claimedSlot = true,
                        // Unlimited runs consume the whole staged set, so the stable
                        // mirror boundary may advance afterwards.
                        stageBoundaryCommit = effectiveBatchLimit == Int.MAX_VALUE,
                        rclone = rclone,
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
