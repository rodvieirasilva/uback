package uback.rodvieirasilva.github.io.transfer

import android.content.Context
import java.io.File
import java.util.UUID
import org.json.JSONObject
import uback.rodvieirasilva.github.io.backup.BackupItemPayload
import uback.rodvieirasilva.github.io.backup.BackupJobRequest
import uback.rodvieirasilva.github.io.root.RootStaging

/** rclone settings resolved for one backup window (see [RcloneArgs] for precedence). */
data class RcloneRun(
    val binary: String,
    val root: Boolean = false,
    /** Post-copy verification: "files" (this run's writes), "folder" (whole tree) or "none". */
    val verify: String = "files",
    val globalArgs: List<String> = emptyList(),
    val jobArgs: List<String> = emptyList(),
)

/**
 * Optional rclone transfer engine: one rclone process per source root instead of one
 * SMB round-trip per file. The destination is an rclone remote configured at runtime
 * from the existing SMB settings; credentials never touch argv or logs.
 *
 * The strict verification gate is kept: every file written by the copy is read back
 * and compared byte-for-byte (`rclone check --download`) before anything is finalized
 * (and before crop mode may delete a local file).
 */
object RcloneBackup {
    const val REMOTE_NAME = "nas"

    data class Stats(
        val transferred: Int = 0,
        val skipped: Int = 0,
        val failed: Int = 0,
        val bytes: Long = 0,
    )

    /** rclone exit codes: 0 ok, 9 nothing transferred, everything else is an error. */
    fun isSuccess(exit: Int): Boolean = exit == 0 || exit == 9

    /** Remote spec `<name>:<share>/<basePath>/<sub>` (the SMB server exposes shares as dirs). */
    fun remoteSpec(remote: String, share: String, basePath: String, sub: String): String {
        val path = listOf(share, basePath, sub)
            .map { it.trim('/') }
            .filter { it.isNotEmpty() }
            .joinToString("/")
        return if (path.isEmpty()) "$remote:" else "$remote:$path"
    }

    /** rclone config file content for the SMB destination (pass already obscured). */
    fun renderConfig(remote: String, host: String, port: Int, user: String, obscuredPass: String): String =
        buildString {
            appendLine("[$remote]")
            appendLine("type = smb")
            appendLine("host = $host")
            if (port != 445) appendLine("port = $port")
            if (user.isNotEmpty()) appendLine("user = $user")
            appendLine("pass = $obscuredPass")
        }

    /** Parses one `--use-json-log` line into (msg, object). */
    fun parseEvent(line: String): Pair<String, String>? = runCatching {
        val obj = JSONObject(line)
        val msg = obj.optString("msg")
        if (msg.isEmpty()) return null
        msg to obj.optString("object")
    }.getOrNull()

    /** True when [msg] reports a file that was written (or moved) to the destination. */
    fun isWritten(msg: String): Boolean =
        msg.startsWith("Copied") || msg.startsWith("Updated") || msg.startsWith("Moved")

    /**
     * Executes copy + verified read-back for every planned invocation and finalizes
     * each item. Returns the aggregate counters.
     */
    fun run(
        context: Context,
        request: BackupJobRequest,
        settings: RcloneRun,
        onProgress: (bytesDone: Long, currentFile: String) -> Unit,
        isCancelled: () -> Boolean,
        onItemVerified: (BackupItemPayload, TransferOutcome) -> Unit,
    ): Stats {
        val configFile = File(context.cacheDir, "rclone-${UUID.randomUUID()}.conf")
        val listFile = File(context.cacheDir, "rclone-${UUID.randomUUID()}.files")
        val copiedFile = File(context.cacheDir, "rclone-${UUID.randomUUID()}.copied")
        val cacheDir = if (settings.root) {
            ROOT_CACHE_DIR
        } else {
            File(context.cacheDir, "rclone-cache").absolutePath
        }
        var stats = Stats()
        try {
            writePrivateConfig(configFile, request, settings)
            val plan = RclonePlanner.plan(request.items)
            stats = stats.copy(failed = plan.unmapped.size)
            val itemByKey = request.items.associateBy { itemKey(it) }
            var bytesDone = 0L
            for (invocation in plan.invocations) {
                if (isCancelled()) break
                val remote = remoteSpec(
                    REMOTE_NAME,
                    request.smbConfig.share,
                    request.smbConfig.basePath,
                    invocation.remoteRoot,
                )
                listFile.writeText(invocation.files.joinToString("\n", postfix = "\n"))
                copiedFile.delete()
                val copyExit = exec(
                    argv = listOf(settings.binary) +
                        RcloneArgs.copyArgs(
                            localSource = invocation.localRoot,
                            remoteDest = remote,
                            configPath = configFile.absolutePath,
                            cacheDir = cacheDir,
                            globalArgs = settings.globalArgs,
                            jobArgs = settings.jobArgs,
                        ) +
                        listOf("--files-from", listFile.absolutePath),
                    root = settings.root,
                    copiedFile = copiedFile,
                    onProgress = { name ->
                        val item = itemByKey["${invocation.localRoot}/$name"]
                        if (item != null) {
                            bytesDone += item.sizeBytes
                            onProgress(bytesDone, item.fileName)
                        }
                    },
                )
                if (!isSuccess(copyExit)) {
                    stats = stats.copy(failed = stats.failed + invocation.files.size)
                    continue
                }
                val copied = copiedFile.takeIf { it.exists() }
                    ?.readLines()?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
                val verified = verify(
                    invocation = invocation,
                    remote = remote,
                    configFile = configFile,
                    cacheDir = cacheDir,
                    copied = copied,
                    settings = settings,
                    // Crop deletes originals: verify even files the copy skipped.
                    verifyAll = request.mode == "crop" || settings.verify == "folder",
                )
                for (file in invocation.files) {
                    val item = itemByKey["${invocation.localRoot}/$file"] ?: continue
                    when {
                        file !in verified -> stats = stats.copy(failed = stats.failed + 1)
                        file in copied -> {
                            stats = stats.copy(
                                transferred = stats.transferred + 1,
                                bytes = stats.bytes + item.sizeBytes,
                            )
                            onItemVerified(item, TransferOutcome.TRANSFERRED_VERIFIED)
                        }
                        else -> {
                            stats = stats.copy(
                                skipped = stats.skipped + 1,
                                bytes = stats.bytes + item.sizeBytes,
                            )
                            onItemVerified(item, TransferOutcome.SKIPPED_ALREADY_VERIFIED)
                        }
                    }
                }
            }
        } finally {
            configFile.delete()
            listFile.delete()
            copiedFile.delete()
            if (settings.root) {
                exec(listOf("rm", "-rf", cacheDir), root = true)
            } else {
                File(cacheDir).deleteRecursively()
            }
        }
        return stats
    }

    /** Read-back verification of what was written this run; returns the verified paths. */
    private fun verify(
        invocation: RclonePlanner.Invocation,
        remote: String,
        configFile: File,
        cacheDir: String,
        copied: Set<String>,
        settings: RcloneRun,
        verifyAll: Boolean,
    ): Set<String> {
        val toVerify = if (verifyAll) invocation.files.toSet() else copied
        // "none": trust rclone's own copy checks (it verifies sizes and retries), but
        // crop still goes through the read-back gate above.
        if (settings.verify == "none" && !verifyAll) return invocation.files.toSet()
        if (toVerify.isEmpty()) return copied
        val verifyList = File(configFile.parentFile, "${configFile.name}.verify")
        return try {
            verifyList.writeText(toVerify.joinToString("\n", postfix = "\n"))
            val exit = exec(
                argv = listOf(settings.binary) +
                    RcloneArgs.checkArgs(
                        localSource = invocation.localRoot,
                        remoteDest = remote,
                        configPath = configFile.absolutePath,
                        cacheDir = cacheDir,
                        globalArgs = settings.globalArgs,
                        jobArgs = settings.jobArgs,
                    ) +
                    listOf("--download", "--files-from", verifyList.absolutePath),
                root = settings.root,
            )
            if (isSuccess(exit)) toVerify else emptySet()
        } finally {
            verifyList.delete()
        }
    }

    private fun writePrivateConfig(configFile: File, request: BackupJobRequest, settings: RcloneRun) {
        val obscured = execCapture(
            listOf(settings.binary, "obscure", "-"),
            input = request.smbConfig.password,
        ) ?: error("rclone obscure failed")
        configFile.writeText(
            renderConfig(
                remote = REMOTE_NAME,
                host = request.smbConfig.host,
                port = request.smbConfig.port,
                user = request.smbConfig.username,
                obscuredPass = obscured,
            ),
        )
        configFile.setReadable(false, false)
        configFile.setWritable(false, false)
        configFile.setExecutable(false, false)
        configFile.setReadable(true, true)
        configFile.setWritable(true, true)
    }

    /** Runs rclone (optionally through su) and collects written object names. */
    private fun exec(
        argv: List<String>,
        root: Boolean,
        copiedFile: File? = null,
        onProgress: (String) -> Unit = {},
    ): Int {
        val process = if (root) {
            ProcessBuilder("su", "-c", argv.joinToString(" ") { RootStaging.shellQuote(it) })
        } else {
            ProcessBuilder(argv)
        }.redirectErrorStream(true).start()
        val copied = StringBuilder()
        process.inputStream.bufferedReader().forEachLine { line ->
            val (msg, obj) = parseEvent(line) ?: return@forEachLine
            if (isWritten(msg) && obj.isNotEmpty()) {
                copied.appendLine(obj)
                onProgress(obj)
            }
        }
        val exit = process.waitFor()
        if (copiedFile != null) copiedFile.writeText(copied.toString())
        return exit
    }

    private fun execCapture(argv: List<String>, input: String): String? {
        val process = ProcessBuilder(argv).start()
        process.outputStream.use { it.write(input.toByteArray()) }
        val out = process.inputStream.bufferedReader().readText().trim()
        return out.takeIf { process.waitFor() == 0 && it.isNotEmpty() }
    }

    private fun itemKey(item: BackupItemPayload): String =
        "${item.localPath.substringBeforeLast('/')}/${item.fileName}"

    private const val ROOT_CACHE_DIR = "/data/local/tmp/uback-rclone"
}
