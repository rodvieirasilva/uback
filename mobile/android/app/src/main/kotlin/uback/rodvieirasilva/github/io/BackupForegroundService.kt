package uback.rodvieirasilva.github.io

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

data class BackupItemPayload(
    val id: String,
    val contentUri: String?,
    val fileName: String,
    val localPath: String,
    val sourceFolder: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val isSnapshot: Boolean = false,
    val isReadOnly: Boolean = false,
    val deltaScope: String? = null,
    val deltaMaxRowId: Long = 0L,
)

data class BackupJobRequest(
    val smbConfig: SmbConnectionConfig,
    val mode: String, // "copy" or "crop"
    val deviceFolder: String,
    val items: List<BackupItemPayload>,
    val destinationType: String = "smb_nas",
    val s3Config: S3BackupClient.S3Config? = null,
    val smbParallelEnabled: Boolean = false,
    val smbParallelWorkers: Int = 3,
    /** `manual`, `scheduled` or `gallery_sync` (recorded in the remote execution history). */
    val trigger: String = "manual",
    /** Soft per-run deadline enforced between items (0 = unlimited). */
    val maxRunMinutes: Int = 0,
)

object BackupSessionBus {
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val UI_EMIT_THROTTLE_MS = 80L
    @Volatile
    private var listener: ((Map<String, Any?>) -> Unit)? = null
    private val uiFlushScheduled = AtomicBoolean(false)
    @Volatile
    private var lastUiEmitAtMs = 0L

    private val flushUiRunnable = Runnable {
        uiFlushScheduled.set(false)
        lastUiEmitAtMs = SystemClock.elapsedRealtime()
        val cb = listener ?: return@Runnable
        cb(latestEvent)
    }

    @Volatile
    var latestEvent: Map<String, Any?> = idleState()
        private set

    @Volatile
    var pendingRequest: BackupJobRequest? = null

    val isRunning = AtomicBoolean(false)
    val cancelRequested = AtomicBoolean(false)
    val pauseRequested = AtomicBoolean(false)
    private val pauseLock = Object()

    fun requestPause() {
        if (!isRunning.get() || cancelRequested.get()) return
        pauseRequested.set(true)
        val snap = latestEvent.toMutableMap()
        if (snap["state"] == "running") {
            snap["state"] = "paused"
            snap["stage"] = "paused"
            emit(snap)
        }
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    fun requestResume() {
        pauseRequested.set(false)
        val snap = latestEvent.toMutableMap()
        if (snap["state"] == "paused") {
            snap["state"] = "running"
            snap["stage"] = "resuming"
            emit(snap)
        }
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    fun requestCancel() {
        cancelRequested.set(true)
        pauseRequested.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    fun waitIfPaused(onEnterPaused: () -> Unit, onResumed: () -> Unit) {
        if (!pauseRequested.get()) return
        onEnterPaused()
        synchronized(pauseLock) {
            while (pauseRequested.get() && !cancelRequested.get()) {
                runCatching { pauseLock.wait(250L) }
            }
        }
        if (cancelRequested.get()) {
            throw InterruptedException("Backup cancelled while paused")
        }
        onResumed()
    }

    fun idleState(): Map<String, Any?> = mapOf(
        "state" to "idle",
        "stage" to "idle",
        "total" to 0,
        "transferred" to 0,
        "skipped" to 0,
        "failed" to 0,
        "remaining" to 0,
        "bytesTransferred" to 0L,
        "totalBytes" to 0L,
        "elapsedMs" to 0L,
        "etaMs" to -1L,
        "currentFile" to "",
        "currentFileBytes" to 0L,
        "currentFileTotalBytes" to 0L,
        "currentFileElapsedMs" to 0L,
        "errors" to emptyList<Map<String, String>>(),
    )

    fun setListener(cb: ((Map<String, Any?>) -> Unit)?) {
        listener = cb
        if (cb != null) {
            val snap = latestEvent
            mainHandler.post { cb(snap) }
        }
    }

    fun clearListenerIfMatches(expected: ((Map<String, Any?>) -> Unit)?) {
        if (expected == null || listener === expected) {
            listener = null
        }
    }

    /**
     * Coalesces high-frequency `"running"` progress emissions so Android's MainLooper
     * and Flutter's EventChannel never get flooded during fast hash checks or skips,
     * while delivering state transitions (`paused`, `completed`, `cancelled`, `error`) immediately.
     */
    fun emit(event: Map<String, Any?>) {
        val prevState = latestEvent["state"]
        latestEvent = event
        if (listener == null) return

        val newState = event["state"]
        val isStateTransition = newState != prevState || newState != "running"
        val now = SystemClock.elapsedRealtime()
        val elapsedSinceLast = now - lastUiEmitAtMs

        if (isStateTransition || elapsedSinceLast >= UI_EMIT_THROTTLE_MS) {
            mainHandler.removeCallbacks(flushUiRunnable)
            uiFlushScheduled.set(false)
            lastUiEmitAtMs = now
            mainHandler.post { listener?.invoke(latestEvent) }
        } else if (uiFlushScheduled.compareAndSet(false, true)) {
            val delayMs = (UI_EMIT_THROTTLE_MS - elapsedSinceLast).coerceIn(16L, UI_EMIT_THROTTLE_MS)
            mainHandler.postDelayed(flushUiRunnable, delayMs)
        }
    }

    fun reEmitLatest() {
        val cb = listener ?: return
        val snap = latestEvent
        mainHandler.post { cb(snap) }
    }
}

class BackupForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                BackupSessionBus.requestCancel()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                BackupSessionBus.requestPause()
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                BackupSessionBus.requestResume()
                return START_NOT_STICKY
            }
        }

        val request = BackupSessionBus.pendingRequest
        if (request == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        BackupSessionBus.pendingRequest = null

        ensureNotificationChannel()
        val modeVerb = if (request.mode == "crop") "Moving" else "Backing up"
        val initialNotification = buildProgressNotification(
            title = "UBack • $modeVerb media (0%)",
            summary = "Preparing ${request.items.size} files...",
            detail = "Connecting to SMB server",
            permille = 0,
            indeterminate = true,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        acquireLocks()
        activeJob?.cancel()
        activeJob = serviceScope.launch {
            try {
                runBackup(request)
            } finally {
                releaseLocks()
                BackupSessionBus.isRunning.set(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun runBackup(request: BackupJobRequest) {
        BackupSessionBus.isRunning.set(true)
        BackupSessionBus.cancelRequested.set(false)
        BackupSessionBus.pauseRequested.set(false)

        val total = request.items.size
        val totalBytes = request.items.sumOf { it.sizeBytes }
        val runStartedAtMs = System.currentTimeMillis()
        val runSources = request.items.map { it.sourceFolder }.distinct().sorted()
        var finalRunStatus = "completed"
        var deadlineReached = false
        val deadlineAtMs = if (request.maxRunMinutes > 0) {
            SystemClock.elapsedRealtime() + request.maxRunMinutes * 60_000L
        } else {
            0L
        }
        var transferred = 0
        var skipped = 0
        var failed = 0
        var completedBytes = 0L
        val errors = mutableListOf<Map<String, String>>()
        var activeElapsedMs = 0L
        var activeSegmentStartMs = SystemClock.elapsedRealtime()
        var fileActiveElapsedMs = 0L
        var fileSegmentStartMs = 0L
        var latestStage = "connecting"
        var latestFile = ""
        var latestInFlightBytes = 0L
        var latestFileBytes = 0L
        var latestFileTotalBytes = 0L
        var lastNotifUpdateMs = 0L
        var lastNotifState = ""

        fun currentElapsedMs(): Long {
            val runningDelta = if (activeSegmentStartMs > 0L) {
                (SystemClock.elapsedRealtime() - activeSegmentStartMs).coerceAtLeast(0L)
            } else {
                0L
            }
            return activeElapsedMs + runningDelta
        }

        fun currentFileElapsedMs(): Long {
            val runningDelta = if (fileSegmentStartMs > 0L) {
                (SystemClock.elapsedRealtime() - fileSegmentStartMs).coerceAtLeast(0L)
            } else {
                0L
            }
            return fileActiveElapsedMs + runningDelta
        }

        fun resetFileTimer(totalBytesForFile: Long) {
            fileActiveElapsedMs = 0L
            fileSegmentStartMs = SystemClock.elapsedRealtime()
            latestFileBytes = 0L
            latestFileTotalBytes = totalBytesForFile
        }

        fun pauseTimer() {
            val now = SystemClock.elapsedRealtime()
            if (activeSegmentStartMs > 0L) {
                activeElapsedMs += (now - activeSegmentStartMs).coerceAtLeast(0L)
                activeSegmentStartMs = 0L
            }
            if (fileSegmentStartMs > 0L) {
                fileActiveElapsedMs += (now - fileSegmentStartMs).coerceAtLeast(0L)
                fileSegmentStartMs = 0L
            }
        }

        fun resumeTimer() {
            val now = SystemClock.elapsedRealtime()
            if (activeSegmentStartMs == 0L) {
                activeSegmentStartMs = now
            }
            if (fileSegmentStartMs == 0L && latestFile.isNotBlank()) {
                fileSegmentStartMs = now
            }
        }

        fun emitProgress(
            state: String,
            stage: String,
            currentFile: String,
            inFlightBytes: Long = 0L,
            fileBytes: Long = latestFileBytes,
            fileTotalBytes: Long = latestFileTotalBytes,
        ) {
            latestStage = stage
            latestFile = currentFile
            latestInFlightBytes = inFlightBytes
            latestFileBytes = fileBytes
            latestFileTotalBytes = fileTotalBytes
            val done = transferred + skipped + failed
            val remaining = (total - done).coerceAtLeast(0)
            val bytesNow = (completedBytes + inFlightBytes).coerceAtMost(totalBytes)
            val elapsedMs = currentElapsedMs()
            val fileElapsedMs = if (currentFile.isNotBlank()) currentFileElapsedMs() else 0L
            val etaMs = when {
                state == "completed" -> 0L
                state == "running" && elapsedMs >= 800L && bytesNow > 0L && totalBytes > bytesNow -> {
                    val bytesPerMs = bytesNow.toDouble() / elapsedMs.toDouble()
                    if (bytesPerMs > 0.0) {
                        ((totalBytes - bytesNow) / bytesPerMs).toLong().coerceAtLeast(0L)
                    } else {
                        -1L
                    }
                }
                else -> -1L
            }
            BackupSessionBus.emit(
                mapOf(
                    "state" to state,
                    "stage" to stage,
                    "total" to total,
                    "transferred" to transferred,
                    "skipped" to skipped,
                    "failed" to failed,
                    "remaining" to remaining,
                    "bytesTransferred" to bytesNow,
                    "totalBytes" to totalBytes,
                    "elapsedMs" to elapsedMs,
                    "etaMs" to etaMs,
                    "currentFile" to currentFile,
                    "currentFileBytes" to fileBytes,
                    "currentFileTotalBytes" to fileTotalBytes,
                    "currentFileElapsedMs" to fileElapsedMs,
                    "errors" to errors.toList(),
                ),
            )
            val modeVerb = if (request.mode == "crop") "Moving" else "Backing up"
            val pct = when {
                totalBytes > 0L -> ((bytesNow * 100L) / totalBytes).toInt().coerceIn(0, 100)
                total > 0 -> ((done * 100) / total).coerceIn(0, 100)
                else -> 0
            }
            val permille = when {
                totalBytes > 0L -> ((bytesNow * 1000L) / totalBytes).toInt().coerceIn(0, 1000)
                total > 0 -> ((done * 1000) / total).coerceIn(0, 1000)
                else -> 0
            }
            val stageLabel = when (stage) {
                "connecting" -> "Connecting to NAS"
                "hashing" -> "Hashing SHA-256"
                "uploading" -> "Uploading"
                "verifying" -> "Verifying SHA-256 read-back"
                "cleaning_up" -> "Freeing local space"
                "retrying" -> "Retrying SMB transfer"
                "paused" -> "Paused — tap Resume to continue"
                "resuming" -> "Resuming transfer"
                else -> stage.replaceFirstChar { it.uppercase() }
            }
            val timingSuffix = if (etaMs >= 0L && state == "running") {
                " • Elapsed ${formatDuration(elapsedMs)} • ETA ~${formatDuration(etaMs)}"
            } else if (elapsedMs > 0L) {
                " • Elapsed ${formatDuration(elapsedMs)}"
            } else {
                ""
            }
            val summary = "$done / $total • $remaining remaining (${formatBytes(bytesNow)} / ${formatBytes(totalBytes)})$timingSuffix"
            val fileProgressSuffix = if (fileElapsedMs >= 5000L && fileTotalBytes > 0L) {
                val filePct = ((fileBytes * 100L) / fileTotalBytes).toInt().coerceIn(0, 100)
                " ($filePct% • ${formatBytes(fileBytes)} / ${formatBytes(fileTotalBytes)})"
            } else {
                ""
            }
            val detail = if (currentFile.isNotBlank()) "$stageLabel: $currentFile$fileProgressSuffix" else stageLabel

            if (state == "running" || state == "paused") {
                val now = SystemClock.elapsedRealtime()
                if (state != lastNotifState || now - lastNotifUpdateMs >= 400L) {
                    lastNotifState = state
                    lastNotifUpdateMs = now
                    updateProgressNotification(
                        title = if (state == "paused") "UBack • Backup paused ($pct%)" else "UBack • $modeVerb media ($pct%)",
                        summary = summary,
                        detail = detail,
                        permille = permille,
                        indeterminate = total == 0,
                        isPaused = state == "paused",
                    )
                }
            } else if (state == "completed" || state == "cancelled" || state == "error") {
                postCompletionNotification(
                    state = state,
                    transferred = transferred,
                    skipped = skipped,
                    failed = failed,
                )
            }
        }

        emitProgress(state = "running", stage = "connecting", currentFile = "")

        fun recordExecutionSummary(status: String) {
            finalRunStatus = status
            val finishedAtMs = System.currentTimeMillis()
            RemoteStateSync.recordExecution(
                applicationContext,
                RemoteStateSync.ExecutionSummary(
                    startedAtMs = runStartedAtMs,
                    finishedAtMs = finishedAtMs,
                    durationMs = currentElapsedMs(),
                    mode = request.mode,
                    destinationType = request.destinationType,
                    status = status,
                    totalItems = total,
                    transferred = transferred,
                    skipped = skipped,
                    failed = failed,
                    bytesTransferred = completedBytes,
                    errorCount = errors.size,
                    sources = runSources,
                    trigger = request.trigger,
                ),
            )
        }

        val runnerCallbacks = BackupRunners.RunnerCallbacks(
            onItemVerified = { item, wasSkipped ->
                if (wasSkipped) skipped++ else transferred++
                completedBytes += item.sizeBytes
                emitProgress(state = "running", stage = "verified", currentFile = item.fileName)
            },
            onItemError = { item, msg ->
                failed++
                errors.add(mapOf("fileName" to item.fileName, "message" to msg))
                emitProgress(state = "running", stage = "error", currentFile = item.fileName)
            },
            onItemProgress = { fileName, stage, inFlight ->
                emitProgress(state = "running", stage = stage, currentFile = fileName, inFlightBytes = inFlight)
            },
            onResetFileTimer = { size -> resetFileTimer(size) },
            onFatalError = { fileName, msg ->
                errors.add(mapOf("fileName" to fileName, "message" to msg))
                recordExecutionSummary("error")
                emitProgress(state = "error", stage = "error", currentFile = "")
            },
            onCancelled = { fileName ->
                recordExecutionSummary("cancelled")
                emitProgress(state = "cancelled", stage = "cancelled", currentFile = fileName)
            },
            onCompleted = { batchDeadlineReached ->
                if (batchDeadlineReached) deadlineReached = true
                val finalState = if (failed > 0) "error" else "completed"
                val status = if (deadlineReached) "partial" else finalState
                recordExecutionSummary(status)
                emitProgress(state = finalState, stage = status, currentFile = "")
            },
            onTouchActivity = {},
        )

        if (request.destinationType == "s3" && request.s3Config != null) {
            BackupRunners.runS3Backup(applicationContext, request, request.s3Config, runnerCallbacks)
            RemoteStateSync.pushStateToS3(applicationContext, request.s3Config, request.deviceFolder)
            return
        }

        val smbClient = SmbTransferClient(request.smbConfig)
        // 1-second heartbeat & stalled-socket watchdog so elapsed timer keeps ticking and
        // any half-dead TCP socket after screen lock / Wi-Fi power-save is aborted & retried.
        val watchdogJob = serviceScope.launch {
            while (isActive && BackupSessionBus.isRunning.get() && !BackupSessionBus.cancelRequested.get()) {
                delay(1000L)
                if (!BackupSessionBus.isRunning.get() || BackupSessionBus.cancelRequested.get()) break
                if (BackupSessionBus.pauseRequested.get()) {
                    smbClient.touchActivity()
                    continue
                }
                emitProgress(
                    state = "running",
                    stage = latestStage,
                    currentFile = latestFile,
                    inFlightBytes = latestInFlightBytes,
                )
                val idleMs = SystemClock.elapsedRealtime() - smbClient.lastActivityAtMs.get()
                if (idleMs > 35_000L && latestStage in setOf("connecting", "uploading", "verifying", "retrying")) {
                    android.util.Log.w(
                        "UBack",
                        "SMB socket stalled for ${idleMs}ms during $latestStage ($latestFile); forcing socket reset",
                    )
                    smbClient.forceAbortStalledSocket()
                }
            }
        }
        var smbConnected = false
        var executionRecorded = false
        try {
            var lastConnectErr: Throwable? = null
            for (attempt in 1..3) {
                try {
                    smbClient.reconnect()
                    lastConnectErr = null
                    smbConnected = true
                    break
                } catch (e: Throwable) {
                    lastConnectErr = e
                    android.util.Log.w("UBack", "SMB initial connect attempt $attempt/3 failed: ${e.message}")
                    if (attempt < 3) Thread.sleep(600L * attempt)
                }
            }
            if (lastConnectErr != null) throw lastConnectErr
            val zone = ZoneId.systemDefault()
            RemoteStateSync.pullAndMergeFromSmb(
                context = applicationContext,
                smbClient = smbClient,
                basePath = request.smbConfig.basePath,
                deviceFolder = request.deviceFolder,
            )
            val sequentialItems = BackupRunners.runParallelSmbSmallFiles(
                context = applicationContext,
                request = request,
                zone = zone,
                cb = runnerCallbacks.copy(onTouchActivity = { smbClient.touchActivity() }),
            )

            for (item in sequentialItems) {
                if (deadlineAtMs > 0L && SystemClock.elapsedRealtime() >= deadlineAtMs) {
                    deadlineReached = true
                    break
                }
                val pauseGate = {
                    BackupSessionBus.waitIfPaused(
                        onEnterPaused = {
                            pauseTimer()
                            emitProgress(state = "paused", stage = "paused", currentFile = item.fileName)
                        },
                        onResumed = {
                            resumeTimer()
                            emitProgress(state = "running", stage = "resuming", currentFile = item.fileName)
                        },
                    )
                }
                try {
                    pauseGate()
                } catch (_: InterruptedException) {
                    finalRunStatus = "cancelled"
                    emitProgress(state = "cancelled", stage = "cancelled", currentFile = item.fileName)
                    return
                }
                if (BackupSessionBus.cancelRequested.get()) {
                    finalRunStatus = "cancelled"
                    emitProgress(state = "cancelled", stage = "cancelled", currentFile = item.fileName)
                    return
                }

                val localDate = Instant.ofEpochMilli(item.createdAtMs).atZone(zone).toLocalDate()
                val yyyy = "%04d".format(localDate.year)
                val mm = "%02d".format(localDate.monthValue)
                val remoteDirRel = listOf(
                    request.smbConfig.basePath,
                    request.deviceFolder,
                    item.sourceFolder,
                    yyyy,
                    mm,
                ).filter { it.isNotBlank() }.joinToString("/")

                try {
                    resetFileTimer(item.sizeBytes)
                    val result = smbClient.backupFileWithVerification(
                        localFile = File(item.localPath),
                        remoteDirRel = remoteDirRel,
                        fileName = item.fileName,
                        createdAtMs = item.createdAtMs,
                        onStage = { stage ->
                            val inFlight = if (stage == "verifying") item.sizeBytes else latestInFlightBytes
                            emitProgress(
                                state = "running",
                                stage = stage,
                                currentFile = item.fileName,
                                inFlightBytes = inFlight,
                                fileBytes = 0L,
                                fileTotalBytes = item.sizeBytes,
                            )
                        },
                        onBytesProgress = { uploadedBytes ->
                            emitProgress(
                                state = "running",
                                stage = "uploading",
                                currentFile = item.fileName,
                                inFlightBytes = uploadedBytes,
                                fileBytes = uploadedBytes,
                                fileTotalBytes = item.sizeBytes,
                            )
                        },
                        onFileBytesProgress = { stage, processedBytes, fileTotal ->
                            val inFlight = when (stage) {
                                "uploading" -> processedBytes
                                "verifying" -> latestInFlightBytes
                                else -> 0L
                            }
                            emitProgress(
                                state = "running",
                                stage = stage,
                                currentFile = item.fileName,
                                inFlightBytes = inFlight,
                                fileBytes = processedBytes,
                                fileTotalBytes = fileTotal,
                            )
                        },
                        isCancelled = { BackupSessionBus.cancelRequested.get() },
                        waitIfPaused = pauseGate,
                    )

                    // Commit incremental WhatsApp/Telegram delta watermark STRICTLY AFTER verified upload.
                    var deltaCommitted = false
                    if (!item.deltaScope.isNullOrBlank() && item.deltaMaxRowId > 0L) {
                        WhatsAppDeltaState.commitFromDeltaFile(
                            context = applicationContext,
                            scope = item.deltaScope,
                            deltaFile = File(item.localPath),
                            fallbackMaxRowId = item.deltaMaxRowId,
                        )
                        deltaCommitted = true
                    }
                    if (item.id.startsWith("telegram_delta_")) {
                        TelegramDeltaExporter.commitWatermark(applicationContext, item.id)
                        deltaCommitted = true
                    }
                    if (deltaCommitted) {
                        RemoteStateSync.pushStateToSmb(
                            context = applicationContext,
                            smbClient = smbClient,
                            basePath = request.smbConfig.basePath,
                            deviceFolder = request.deviceFolder,
                        )
                    }

                    // Snapshot & delta temp files live in app cache — always remove temp file after verified upload,
                    // never touching actual Android Contacts / SMS / Call Logs or WhatsApp .crypt15 files even in Crop Mode.
                    // Read-only sources (e.g., WhatsApp Databases & Backups) are NEVER deleted locally.
                    if (item.isSnapshot) {
                        runCatching { File(item.localPath).delete() }
                    } else if (request.mode == "crop" && !item.isReadOnly) {
                        // Strict Deletion Gate (Crop Mode): delete ONLY after full SHA-256 verification succeeded!
                        emitProgress(
                            state = "running",
                            stage = "cleaning_up",
                            currentFile = item.fileName,
                            inFlightBytes = item.sizeBytes,
                        )
                        val deleted = MediaCleaner.deleteVerifiedFile(
                            context = applicationContext,
                            localPath = item.localPath,
                            contentUriStr = item.contentUri,
                        )
                        if (!deleted) {
                            errors.add(
                                mapOf(
                                    "fileName" to item.fileName,
                                    "message" to "Verified on NAS, but failed to delete local file (grant All Files Access).",
                                ),
                            )
                            failed++
                            completedBytes += item.sizeBytes
                            emitProgress(state = "running", stage = "verifying", currentFile = item.fileName)
                            continue
                        }
                    }

                    when (result.outcome) {
                        TransferOutcome.TRANSFERRED_VERIFIED -> transferred++
                        TransferOutcome.SKIPPED_ALREADY_VERIFIED -> skipped++
                    }
                    completedBytes += item.sizeBytes
                    emitProgress(state = "running", stage = "verified", currentFile = item.fileName)
                } catch (_: InterruptedException) {
                    finalRunStatus = "cancelled"
                    emitProgress(state = "cancelled", stage = "cancelled", currentFile = item.fileName)
                    return
                } catch (e: Throwable) {
                    // Keep snapshot temp file on failure so "Retry Errors" can re-upload it.
                    android.util.Log.e("UBack", "Backup failed for ${item.fileName}", e)
                    failed++
                    errors.add(
                        mapOf(
                            "fileName" to item.fileName,
                            "message" to (e.message ?: e.javaClass.simpleName),
                        ),
                    )
                    emitProgress(state = "running", stage = "error", currentFile = item.fileName)
                }
            }

            finalRunStatus = when {
                failed > 0 -> "error"
                deadlineReached -> "partial"
                else -> "completed"
            }
            recordExecutionSummary(finalRunStatus)
            executionRecorded = true
            RemoteStateSync.pushStateToSmb(
                context = applicationContext,
                smbClient = smbClient,
                basePath = request.smbConfig.basePath,
                deviceFolder = request.deviceFolder,
            )
            emitProgress(state = "completed", stage = finalRunStatus, currentFile = "")
        } catch (e: Throwable) {
            android.util.Log.e("UBack", "Fatal SMB backup session error", e)
            finalRunStatus = "error"
            errors.add(
                mapOf(
                    "fileName" to "SMB Connection",
                    "message" to (e.message ?: e.javaClass.simpleName),
                ),
            )
            emitProgress(state = "error", stage = "error", currentFile = "")
        } finally {
            watchdogJob.cancel()
            if (!executionRecorded) {
                recordExecutionSummary(finalRunStatus)
                if (smbConnected) {
                    RemoteStateSync.pushStateToSmb(
                        context = applicationContext,
                        smbClient = smbClient,
                        basePath = request.smbConfig.basePath,
                        deviceFolder = request.deviceFolder,
                    )
                }
            }
            runCatching { smbClient.close() }
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "UBack Backup Progress",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows verified SMB backup progress"
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun pauseResumePendingIntent(isPaused: Boolean): PendingIntent {
        val intent = Intent(this, BackupForegroundService::class.java).apply {
            action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
        }
        return PendingIntent.getService(
            this,
            if (isPaused) 3 else 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun stopActionPendingIntent(): PendingIntent {
        val intent = Intent(this, BackupForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        return PendingIntent.getService(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildProgressNotification(
        title: String,
        summary: String,
        detail: String,
        permille: Int,
        indeterminate: Boolean,
        isPaused: Boolean = false,
    ): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n$detail"))
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppPendingIntent())
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(1000, permille, indeterminate)
            .addAction(
                if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (isPaused) "Resume" else "Pause",
                pauseResumePendingIntent(isPaused),
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                stopActionPendingIntent(),
            )
            .build()
    }

    private fun updateProgressNotification(
        title: String,
        summary: String,
        detail: String,
        permille: Int,
        indeterminate: Boolean,
        isPaused: Boolean = false,
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildProgressNotification(title, summary, detail, permille, indeterminate, isPaused),
        )
    }

    private fun postCompletionNotification(
        state: String,
        transferred: Int,
        skipped: Int,
        failed: Int,
    ) {
        val title = when (state) {
            "completed" -> if (failed == 0) "UBack • Backup complete" else "UBack • Completed with errors"
            "cancelled" -> "UBack • Backup stopped"
            else -> "UBack • Backup error"
        }
        val body = "Transferred: $transferred • Skipped: $skipped • Failed: $failed"
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentIntent(openAppPendingIntent())
            .setAutoCancel(true)
            .setOngoing(false)
            .build()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(COMPLETION_NOTIFICATION_ID, notification)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var idx = 0
        while (v >= 1024.0 && idx < units.lastIndex) {
            v /= 1024.0
            idx++
        }
        return if (idx == 0) "$bytes B" else "%.1f %s".format(v, units[idx])
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "uback:backup_wake_lock")
                .apply { acquire(4 * 60 * 60 * 1000L) }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "uback:backup_wifi_lock").apply { acquire() }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wakeLock = null
        wifiLock = null
    }

    override fun onDestroy() {
        BackupSessionBus.requestCancel()
        serviceScope.cancel()
        releaseLocks()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "uback.rodvieirasilva.github.io.ACTION_START"
        const val ACTION_PAUSE = "uback.rodvieirasilva.github.io.ACTION_PAUSE"
        const val ACTION_RESUME = "uback.rodvieirasilva.github.io.ACTION_RESUME"
        const val ACTION_STOP = "uback.rodvieirasilva.github.io.ACTION_STOP"
        private const val CHANNEL_ID = "uback_backup_channel"
        private const val NOTIFICATION_ID = 4201
        private const val COMPLETION_NOTIFICATION_ID = 4202
    }
}
