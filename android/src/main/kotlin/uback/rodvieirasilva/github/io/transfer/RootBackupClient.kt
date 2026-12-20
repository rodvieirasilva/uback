package uback.rodvieirasilva.github.io.transfer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.topjohnwu.superuser.ipc.RootService
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.IBackupCallback
import uback.rodvieirasilva.github.io.IBackupRootService
import uback.rodvieirasilva.github.io.backup.BackupItemPayload
import uback.rodvieirasilva.github.io.backup.BackupJobRequest
import uback.rodvieirasilva.github.io.backup.BackupRootService
import uback.rodvieirasilva.github.io.backup.BackupSessionBus

/**
 * Unprivileged side of the root engine: binds [BackupRootService] on demand,
 * hands it a private config file path (never the payload itself), forwards the
 * user's Stop, and folds the AIDL callbacks into one blocking result.
 */
class RootBackupClient(private val context: Context) : AutoCloseable {
    data class Result(
        val status: Int,
        val transferred: Int,
        val skipped: Int,
        val failed: Int,
        val errorsJson: String = "",
    )

    private val connected = CountDownLatch(1)
    private val finished = CountDownLatch(1)
    private val serviceRef = AtomicReference<IBackupRootService?>()
    private val resultRef = AtomicReference<Result?>()
    private var configPath: String? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            serviceRef.set(IBackupRootService.Stub.asInterface(binder))
            connected.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceRef.set(null)
        }
    }

    fun start(
        request: BackupJobRequest,
        onProgress: (processed: Int, total: Int, bytesDone: Long, currentFile: String) -> Unit,
    ): Result {
        val path = writeConfig(request)
        configPath = path
        val callback = object : IBackupCallback.Stub() {
            override fun onProgress(
                processed: Int,
                total: Int,
                bytesDone: Long,
                currentFile: String?,
            ) {
                onProgress(processed, total, bytesDone, currentFile.orEmpty())
            }

            override fun onFinished(
                status: Int,
                transferred: Int,
                skipped: Int,
                failed: Int,
                errorsJson: String?,
            ) {
                resultRef.set(Result(status, transferred, skipped, failed, errorsJson.orEmpty()))
                finished.countDown()
            }
        }
        RootService.bind(Intent(context, BackupRootService::class.java), connection)
        if (!connected.await(60, TimeUnit.SECONDS)) {
            return errorResult(request, "root service did not start")
        }
        val service = serviceRef.get() ?: return errorResult(request, "root service unavailable")
        service.registerCallback(callback)
        service.startJob(path)
        // Forward the user's Stop to the root process.
        Thread {
            while (!finished.await(1, TimeUnit.SECONDS)) {
                if (BackupSessionBus.cancelRequested.get()) {
                    runCatching { service.cancelJob() }
                    break
                }
            }
        }.apply {
            isDaemon = true
            name = "uback-root-cancel"
            start()
        }
        finished.await()
        runCatching { service.unregisterCallback(callback) }
        return resultRef.get() ?: errorResult(request, "root service returned no result")
    }

    private fun errorResult(request: BackupJobRequest, message: String): Result = Result(
        status = BackupRootService.STATUS_ERROR,
        transferred = 0,
        skipped = 0,
        failed = request.items.size,
        errorsJson = JSONArray()
            .put(JSONObject().put("fileName", "root engine").put("message", message))
            .toString(),
    )

    private fun writeConfig(request: BackupJobRequest): String {
        val smb = request.smbConfig
        val json = JSONObject()
            .put(
                "smb",
                JSONObject()
                    .put("host", smb.host)
                    .put("port", smb.port)
                    .put("share", smb.share)
                    .put("basePath", smb.basePath)
                    .put("username", smb.username)
                    .put("password", smb.password)
                    .put("domain", smb.domain),
            )
            .put("mode", request.mode)
            .put("holdLocalState", request.holdLocalState)
            .put("items", JSONArray().apply { request.items.forEach { put(it.toJson()) } })
        val file = File(context.cacheDir, "root_job_${UUID.randomUUID()}.json")
        file.writeText(json.toString())
        // 0600: only the app (and root) may read it - it carries the SMB password.
        file.setReadable(false, false)
        file.setReadable(true, true)
        file.setWritable(false, false)
        file.setWritable(true, true)
        return file.absolutePath
    }

    override fun close() {
        runCatching { RootService.unbind(connection) }
        configPath?.let { runCatching { File(it).delete() } }
    }
}

private fun BackupItemPayload.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("contentUri", contentUri ?: "")
    .put("fileName", fileName)
    .put("localPath", localPath)
    .put("sourceFolder", sourceFolder)
    .put("sizeBytes", sizeBytes)
    .put("createdAtMs", createdAtMs)
    .put("isSnapshot", isSnapshot)
    .put("isReadOnly", isReadOnly)
    .put("deltaScope", deltaScope ?: "")
    .put("deltaMaxRowId", deltaMaxRowId)
    .put("remoteDirRel", remoteDirRel ?: "")
