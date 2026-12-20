package uback.rodvieirasilva.github.io.backup

import android.content.Context
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import uback.rodvieirasilva.github.io.UbackLog
import uback.rodvieirasilva.github.io.chat.telegram.TelegramDeltaExporter
import uback.rodvieirasilva.github.io.chat.whatsapp.WhatsAppDeltaState
import uback.rodvieirasilva.github.io.transfer.MediaCleaner
import uback.rodvieirasilva.github.io.transfer.RemoteStateSync
import uback.rodvieirasilva.github.io.transfer.S3BackupClient
import uback.rodvieirasilva.github.io.transfer.SmbTransferClient
import uback.rodvieirasilva.github.io.transfer.TransferOutcome

/**
 * Modular transfer runners extracted from [BackupForegroundService] to keep each file focused
 * and avoid duplicating post-verification watermark/cleanup logic.
 */
object BackupRunners {
    private const val TAG = "UBack"
    private const val SMALL_FILE_THRESHOLD_BYTES = 5L * 1024L * 1024L

    data class RunnerCallbacks(
        val onItemVerified: (item: BackupItemPayload, skipped: Boolean) -> Unit,
        val onItemError: (item: BackupItemPayload, message: String) -> Unit,
        val onItemProgress: (fileName: String, stage: String, inFlightBytes: Long) -> Unit,
        val onResetFileTimer: (Long) -> Unit,
        val onFatalError: (fileName: String, message: String) -> Unit,
        val onCancelled: (fileName: String) -> Unit,
        val onCompleted: (deadlineReached: Boolean) -> Unit,
        val onTouchActivity: () -> Unit,
    )

    fun finalizeVerifiedItem(
        context: Context,
        mode: String,
        item: BackupItemPayload,
        holdLocalState: Boolean = false,
    ) {
        if (holdLocalState) return
        if (!item.deltaScope.isNullOrBlank() && item.deltaMaxRowId > 0L) {
            WhatsAppDeltaState.commitFromDeltaFile(
                context = context,
                scope = item.deltaScope,
                deltaFile = File(item.localPath),
                fallbackMaxRowId = item.deltaMaxRowId,
            )
        }
        if (item.id.startsWith("telegram_delta_")) {
            TelegramDeltaExporter.commitWatermark(context, item.id)
        }
        if (item.isSnapshot) {
            runCatching { File(item.localPath).delete() }
        } else if (mode == "crop" && !item.isReadOnly) {
            MediaCleaner.deleteVerifiedFile(context, item.localPath, item.contentUri)
        }
    }

    fun runS3Backup(
        context: Context,
        request: BackupJobRequest,
        s3Cfg: S3BackupClient.S3Config,
        cb: RunnerCallbacks,
    ) {
        val (ok, msg) = S3BackupClient.testConnection(s3Cfg)
        if (!ok) {
            cb.onFatalError("S3 Connection", msg)
            return
        }
        RemoteStateSync.pullAndMergeFromS3(context, s3Cfg, request.deviceFolder)
        val zone = ZoneId.systemDefault()
        val deadlineAtMs = if (request.maxRunMinutes > 0) {
            android.os.SystemClock.elapsedRealtime() + request.maxRunMinutes * 60_000L
        } else {
            0L
        }
        var deadlineReached = false
        for (item in request.items) {
            if (deadlineAtMs > 0L && android.os.SystemClock.elapsedRealtime() >= deadlineAtMs) {
                deadlineReached = true
                break
            }
            if (BackupSessionBus.cancelRequested.get()) {
                cb.onCancelled(item.fileName)
                return
            }
            val localDate = Instant.ofEpochMilli(item.createdAtMs).atZone(zone).toLocalDate()
            val relPath = if (!item.remoteDirRel.isNullOrBlank()) {
                listOf(request.deviceFolder, item.remoteDirRel, item.fileName)
                    .filter { it.isNotBlank() }
                    .joinToString("/")
            } else {
                listOf(
                    request.deviceFolder,
                    item.sourceFolder,
                    "%04d".format(localDate.year),
                    "%02d".format(localDate.monthValue),
                    item.fileName,
                ).filter { it.isNotBlank() }.joinToString("/")
            }
            try {
                cb.onResetFileTimer(item.sizeBytes)
                cb.onItemProgress(item.fileName, "uploading", 0L)
                val outcome = S3BackupClient.uploadAndVerify(
                    cfg = s3Cfg,
                    localFile = File(item.localPath),
                    relativePath = relPath,
                    onProgress = { copied -> cb.onItemProgress(item.fileName, "uploading", copied) },
                    isCancelled = { BackupSessionBus.cancelRequested.get() },
                )
                finalizeVerifiedItem(context, request.mode, item, request.holdLocalState)
                if (!request.holdLocalState &&
                    ((!item.deltaScope.isNullOrBlank() && item.deltaMaxRowId > 0L) ||
                        item.id.startsWith("telegram_delta_"))
                ) {
                    RemoteStateSync.pushStateToS3(context, s3Cfg, request.deviceFolder)
                }
                cb.onItemVerified(item, outcome.skipped)
            } catch (_: InterruptedException) {
                cb.onCancelled(item.fileName)
                return
            } catch (e: Throwable) {
                cb.onItemError(item, e.message ?: e.javaClass.simpleName)
            }
        }
        cb.onCompleted(deadlineReached)
    }

    /**
     * Runs small non-snapshot files (<= 5 MB) concurrently across bounded SMB workers and returns
     * the remaining items to be processed sequentially on the primary connection.
     */
    fun runParallelSmbSmallFiles(
        context: Context,
        request: BackupJobRequest,
        zone: ZoneId,
        cb: RunnerCallbacks,
    ): List<BackupItemPayload> {
        if (!request.smbParallelEnabled) return request.items
        val (smallItems, largeItems) = request.items.partition {
            !it.isSnapshot && it.sizeBytes <= SMALL_FILE_THRESHOLD_BYTES
        }
        if (smallItems.size < 2) return request.items

        val workerCount = request.smbParallelWorkers.coerceIn(2, 4)
        UbackLog.i(TAG, "SMB parallel small-file workers active: ${smallItems.size} small files across $workerCount workers")
        val queue = ConcurrentLinkedQueue(smallItems)
        val counterLock = Any()
        val pool = Executors.newFixedThreadPool(workerCount)
        try {
            val tasks = (1..workerCount).map {
                pool.submit {
                    val workerClient = SmbTransferClient(request.smbConfig)
                    try {
                        workerClient.reconnect()
                        while (!BackupSessionBus.cancelRequested.get()) {
                            val item = queue.poll() ?: break
                            val localDate = Instant.ofEpochMilli(item.createdAtMs).atZone(zone).toLocalDate()
                            val remoteDirRel = listOf(
                                request.smbConfig.basePath,
                                request.deviceFolder,
                                item.sourceFolder,
                                "%04d".format(localDate.year),
                                "%02d".format(localDate.monthValue),
                            ).filter { it.isNotBlank() }.joinToString("/")
                            try {
                                val result = workerClient.backupFileWithVerification(
                                    localFile = File(item.localPath),
                                    remoteDirRel = remoteDirRel,
                                    fileName = item.fileName,
                                    createdAtMs = item.createdAtMs,
                                    onStage = {},
                                    onBytesProgress = {},
                                    isCancelled = { BackupSessionBus.cancelRequested.get() },
                                )
                                finalizeVerifiedItem(context, request.mode, item, request.holdLocalState)
                                synchronized(counterLock) {
                                    cb.onTouchActivity()
                                    cb.onItemVerified(item, result.outcome == TransferOutcome.SKIPPED_ALREADY_VERIFIED)
                                }
                            } catch (_: InterruptedException) {
                                break
                            } catch (e: Throwable) {
                                synchronized(counterLock) {
                                    cb.onItemError(item, e.message ?: e.javaClass.simpleName)
                                }
                            }
                        }
                    } finally {
                        workerClient.close()
                    }
                }
            }
            tasks.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        return largeItems
    }
}
