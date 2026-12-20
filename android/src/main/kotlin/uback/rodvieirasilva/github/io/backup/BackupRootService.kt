package uback.rodvieirasilva.github.io.backup

import android.content.Intent
import android.os.IBinder
import android.os.RemoteCallbackList
import com.topjohnwu.superuser.ipc.RootService
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.IBackupCallback
import uback.rodvieirasilva.github.io.IBackupRootService
import uback.rodvieirasilva.github.io.chat.telegram.TelegramDeltaExporter
import uback.rodvieirasilva.github.io.chat.whatsapp.WhatsAppDeltaState
import uback.rodvieirasilva.github.io.transfer.MediaCleaner
import uback.rodvieirasilva.github.io.transfer.SmbConnectionConfig
import uback.rodvieirasilva.github.io.transfer.SmbTransferClient
import uback.rodvieirasilva.github.io.transfer.TransferOutcome

/**
 * Backup engine running inside the libsu root process (`app_process` + AIDL).
 *
 * The unprivileged app writes the job description to a private cache file and
 * passes only its path. Local I/O, hashing, the SMB2 transfer, the SHA-256
 * read-back verification and (crop) deletion all happen here as root, so
 * root-only sources are read in place - no staged copy in cacheDir. Progress
 * travels back as lightweight AIDL callbacks.
 */
class BackupRootService : RootService() {
    private val callbacks = RemoteCallbackList<IBackupCallback>()
    private val cancelled = AtomicBoolean(false)
    private var worker: Thread? = null

    private val binder = object : IBackupRootService.Stub() {
        override fun startJob(configPath: String?) {
            if (configPath == null) return
            if (worker?.isAlive == true) return
            cancelled.set(false)
            worker = Thread({ runJob(configPath) }, "uback-root-backup").apply { start() }
        }

        override fun cancelJob() {
            cancelled.set(true)
        }

        override fun registerCallback(callback: IBackupCallback?) {
            if (callback != null) callbacks.register(callback)
        }

        override fun unregisterCallback(callback: IBackupCallback?) {
            if (callback != null) callbacks.unregister(callback)
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        cancelled.set(true)
        callbacks.kill()
        super.onDestroy()
    }

    private fun runJob(configPath: String) {
        var status = STATUS_COMPLETED
        var transferred = 0
        var skipped = 0
        var failed = 0
        var bytesDone = 0L
        val errors = JSONArray()
        try {
            val config = JSONObject(File(configPath).readText())
            val smb = SmbConnectionConfig.fromMap(config.getJSONObject("smb").toMap())
            val mode = config.optString("mode", "copy")
            val holdLocalState = config.optBoolean("holdLocalState", false)
            val items = config.getJSONArray("items")
            val client = SmbTransferClient(smb)
            try {
                client.reconnect()
                for (index in 0 until items.length()) {
                    if (cancelled.get()) {
                        status = STATUS_CANCELLED
                        break
                    }
                    val item = items.getJSONObject(index).toItem()
                    try {
                        val result = client.backupFileWithVerification(
                            localFile = File(item.localPath),
                            remoteDirRel = item.remoteDirRel ?: item.sourceFolder,
                            fileName = item.fileName,
                            createdAtMs = item.createdAtMs,
                            onStage = {},
                            onBytesProgress = {},
                            isCancelled = { cancelled.get() },
                        )
                        when (result.outcome) {
                            TransferOutcome.TRANSFERRED_VERIFIED -> transferred++
                            TransferOutcome.SKIPPED_ALREADY_VERIFIED -> skipped++
                        }
                        bytesDone += item.sizeBytes
                        if (!holdLocalState) finalizeItem(item, mode)
                    } catch (_: InterruptedException) {
                        status = STATUS_CANCELLED
                        break
                    } catch (e: Throwable) {
                        failed++
                        errors.put(
                            JSONObject()
                                .put("fileName", item.fileName)
                                .put("message", e.message ?: e.javaClass.simpleName),
                        )
                    }
                    emitProgress(index + 1, items.length(), bytesDone, item.fileName)
                }
                if (failed > 0 && status == STATUS_COMPLETED) status = STATUS_ERROR
            } finally {
                runCatching { client.close() }
            }
        } catch (e: Throwable) {
            status = STATUS_ERROR
            errors.put(
                JSONObject()
                    .put("fileName", "root engine")
                    .put("message", e.message ?: e.javaClass.simpleName),
            )
        } finally {
            File(configPath).delete()
            emitFinished(status, transferred, skipped, failed, errors.toString())
        }
    }

    /** Post-transfer duties - only ever called after the SHA-256 read-back passed. */
    private fun finalizeItem(item: BackupItemPayload, mode: String) {
        if (!item.deltaScope.isNullOrBlank() && item.deltaMaxRowId > 0L) {
            WhatsAppDeltaState.commitFromDeltaFile(
                context = applicationContext,
                scope = item.deltaScope,
                deltaFile = File(item.localPath),
                fallbackMaxRowId = item.deltaMaxRowId,
            )
        }
        if (item.id.startsWith("telegram_delta_")) {
            TelegramDeltaExporter.commitWatermark(applicationContext, item.id)
        }
        if (item.isSnapshot) {
            runCatching { File(item.localPath).delete() }
        } else if (mode == "crop" && !item.isReadOnly) {
            // Running as root: verified root-owned sources can be deleted directly.
            MediaCleaner.deleteVerifiedFile(applicationContext, item.localPath, item.contentUri)
        }
    }

    private fun emitProgress(processed: Int, total: Int, bytesDone: Long, currentFile: String) {
        val count = callbacks.beginBroadcast()
        try {
            for (index in 0 until count) {
                runCatching {
                    callbacks.getBroadcastItem(index)
                        .onProgress(processed, total, bytesDone, currentFile)
                }
            }
        } finally {
            callbacks.finishBroadcast()
        }
    }

    private fun emitFinished(
        status: Int,
        transferred: Int,
        skipped: Int,
        failed: Int,
        errorsJson: String,
    ) {
        val count = callbacks.beginBroadcast()
        try {
            for (index in 0 until count) {
                runCatching {
                    callbacks.getBroadcastItem(index)
                        .onFinished(status, transferred, skipped, failed, errorsJson)
                }
            }
        } finally {
            callbacks.finishBroadcast()
        }
    }

    companion object {
        const val STATUS_COMPLETED = 0
        const val STATUS_CANCELLED = 1
        const val STATUS_ERROR = 2
    }
}

private fun JSONObject.toMap(): Map<String, Any?> =
    keys().asSequence().associateWith { key -> get(key).takeUnless { it == JSONObject.NULL } }

private fun JSONObject.toItem(): BackupItemPayload = BackupItemPayload(
    id = optString("id"),
    contentUri = optString("contentUri").takeIf { it.isNotEmpty() },
    fileName = optString("fileName"),
    localPath = optString("localPath"),
    sourceFolder = optString("sourceFolder"),
    sizeBytes = optLong("sizeBytes"),
    createdAtMs = optLong("createdAtMs"),
    isSnapshot = optBoolean("isSnapshot"),
    isReadOnly = optBoolean("isReadOnly"),
    deltaScope = optString("deltaScope").takeIf { it.isNotEmpty() },
    deltaMaxRowId = optLong("deltaMaxRowId"),
    remoteDirRel = optString("remoteDirRel").takeIf { it.isNotEmpty() },
)
