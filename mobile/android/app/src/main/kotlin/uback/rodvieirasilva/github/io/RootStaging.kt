package uback.rodvieirasilva.github.io

import android.content.Context
import java.io.File

/**
 * Materializes root-only source folders (e.g. `/data/adb` services) into the app cache.
 *
 * `su` streams a tar archive as root and the app process extracts it, so staged files keep
 * the app's uid/SELinux label: they stay readable for the transfer and deletable after the
 * verified upload (`isSnapshot`). Nothing is staged when no folder requests root access.
 *
 * Staged data never outlives a run: [finishRun] is called when the run ends (any outcome),
 * [clear] also runs from the service's `onDestroy` and at app start. Stable mirrors
 * (Maildir) are staged incrementally: only files newer than the last committed boundary
 * are copied, and the boundary only advances after a completed unlimited run.
 */
object RootStaging {
    data class Staged(
        val folders: List<CustomFolderSpec>,
        val stagedRoots: List<String>,
    )

    /** Snapshot boundary per stable folder, committed only after a successful run. */
    private val pendingMarks = mutableMapOf<String, Long>()

    fun stage(context: Context, folders: List<CustomFolderSpec>, enabled: Boolean = true): Staged {
        val rootFolders = folders.filter { it.rootBacked }
        if (rootFolders.isEmpty()) return Staged(folders, emptyList())
        // rclone-root runs read the original paths as root: no staged copy at all.
        if (!enabled) return Staged(folders, emptyList())

        val base = cacheDir(context)
        if (BackupSessionBus.isRunning.get()) {
            // A backup owns the staged tree: reuse it as-is, never wipe or re-stage.
            val stagedById = rootFolders.mapNotNull { folder ->
                val target = targetDir(base, folder.id)
                if (target.exists()) folder.id to target.absolutePath else null
            }.toMap()
            return adjusted(folders, stagedById)
        }

        base.deleteRecursively()
        if (!base.mkdirs()) return Staged(folders.filterNot { it.rootBacked }, emptyList())
        val log = File(base, "stage.log")

        val stagedById = mutableMapOf<String, String>()
        for (folder in rootFolders) {
            val target = targetDir(base, folder.id)
            target.mkdirs()
            val staged = when {
                // A single-file exporter stages just that file, not its whole parent.
                folder.fileSource -> {
                    val onlyFile = folder.includePatterns.singleOrNull()
                    onlyFile != null && extract(folder.relativePath, target, log, onlyFile)
                }
                // Stable mirrors only copy what the last committed run did not see.
                !folder.snapshot -> stageNewer(context, folder, target, log)
                else -> extract(folder.relativePath, target, log, null)
            }
            if (staged) {
                stagedById[folder.id] = target.absolutePath
            } else {
                target.deleteRecursively()
            }
        }
        return adjusted(folders, stagedById)
    }

    private fun adjusted(
        folders: List<CustomFolderSpec>,
        stagedById: Map<String, String>,
    ): Staged {
        val adjusted = folders.mapNotNull { folder ->
            if (!folder.rootBacked) return@mapNotNull folder
            stagedById[folder.id]?.let { staged ->
                folder.copy(relativePath = staged, rootBacked = false)
            }
        }
        return Staged(adjusted, stagedById.values.toList())
    }

    private fun cacheDir(context: Context) = File(context.cacheDir, "root_stage")

    private fun targetDir(base: File, id: String): File =
        File(base, id.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    private fun marksDir(context: Context) = File(context.cacheDir, "root_marks")

    private fun markFile(context: Context, id: String): File = markIn(marksDir(context), id)

    private fun markIn(dir: File, id: String): File =
        File(dir, id.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    /** Quotes a path for the root shell (single quotes with `'\''` escaping). */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /** The root-side tar command: whole tree, one file, or a file list from `find`. */
    fun tarCommand(source: String, onlyFile: String?, filesFrom: File?): String = when {
        onlyFile != null -> "tar -cf - -C ${shellQuote(source)} ${shellQuote(onlyFile)}"
        filesFrom != null -> "cd ${shellQuote(source)} && tar -cf - -T ${shellQuote(filesFrom.absolutePath)}"
        else -> "tar -cf - -C ${shellQuote(source)} ."
    }

    /**
     * Snapshot layout for root-backed sources: one timestamped folder per run
     * (never the media YYYY/MM layout), keeping every run until the user prunes.
     */
    fun snapshotDir(remoteSubpath: String, stamp: String, relativeDir: String = ""): String =
        listOf(remoteSubpath.trim('/'), stamp, relativeDir.trim('/'))
            .filter { it.isNotEmpty() }
            .joinToString("/")

    /**
     * Destination dir for a staged root file.
     *
     * [snapshot] = true keeps one timestamped folder per run; false mirrors the
     * source tree at a stable path so re-runs only upload new files (Maildir).
     */
    fun sourceDir(
        remoteSubpath: String,
        stamp: String,
        relativeDir: String,
        snapshot: Boolean,
    ): String = if (snapshot) {
        snapshotDir(remoteSubpath, stamp, relativeDir)
    } else {
        listOf(remoteSubpath.trim('/'), relativeDir.trim('/'))
            .filter { it.isNotEmpty() }
            .joinToString("/")
    }

    /** Records the snapshot boundary of a stable folder; committed by [finishRun]. */
    fun markStaged(stableFolderId: String, boundaryMs: Long) {
        pendingMarks[stableFolderId] = boundaryMs
    }

    /** Removes every staged copy (call when no run is active). */
    fun clear(context: Context) {
        clearDir(cacheDir(context))
    }

    /** Deletes a staging tree; separated from [clear] to stay JVM-testable. */
    fun clearDir(base: File) {
        base.deleteRecursively()
    }

    /**
     * Ends a run: commits the pending boundaries only for a completed run that
     * consumed everything ([commitBoundaries]), then removes the staged tree.
     */
    fun finishRun(context: Context, commitBoundaries: Boolean) {
        finish(cacheDir(context), marksDir(context), commitBoundaries)
    }

    /** JVM-testable core of [finishRun]: a failed/cancelled run never advances a boundary. */
    fun finish(stagingDir: File, boundariesDir: File, commitBoundaries: Boolean) {
        if (commitBoundaries) commitMarks(boundariesDir)
        pendingMarks.clear()
        clearDir(stagingDir)
    }

    private fun commitMarks(dir: File) {
        if (pendingMarks.isEmpty()) return
        dir.mkdirs()
        for ((id, boundary) in pendingMarks) {
            val mark = markIn(dir, id)
            mark.writeText(boundary.toString())
            mark.setLastModified(boundary)
        }
    }

    /** Stages only files newer than the last committed boundary (stable mirrors). */
    private fun stageNewer(
        context: Context,
        folder: CustomFolderSpec,
        target: File,
        log: File,
    ): Boolean {
        val mark = markFile(context, folder.id)
        if (!mark.exists()) return extract(folder.relativePath, target, log, null)
        // The boundary is taken before listing: anything created meanwhile is re-staged.
        val boundary = System.currentTimeMillis()
        val list = File(target.parentFile, "${target.name}.files")
        val listed = runCatching {
            val proc = ProcessBuilder(
                "su",
                "-c",
                "cd ${shellQuote(folder.relativePath)} && " +
                    "find . -type f -newer ${shellQuote(mark.absolutePath)} -print",
            ).redirectError(ProcessBuilder.Redirect.appendTo(log)).start()
            proc.inputStream.use { input -> list.outputStream().use { input.copyTo(it) } }
            proc.waitFor() == 0
        }.getOrDefault(false)
        if (!listed) {
            list.delete()
            UbackLog.w("UBack", "Root staging: could not list new files in ${folder.relativePath}")
            return false
        }
        val staged = if (list.length() == 0L) {
            true
        } else {
            extract(folder.relativePath, target, log, null, filesFrom = list)
        }
        list.delete()
        if (staged) markStaged(folder.id, boundary)
        return staged
    }

    private fun extract(
        source: String,
        target: File,
        log: File,
        onlyFile: String?,
        filesFrom: File? = null,
    ): Boolean = runCatching {
        val rootTar = ProcessBuilder("su", "-c", tarCommand(source, onlyFile, filesFrom))
            .redirectError(ProcessBuilder.Redirect.appendTo(log))
            .start()
        val extractor = ProcessBuilder("tar", "-xf", "-", "-C", target.absolutePath)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            .start()
        rootTar.inputStream.use { input ->
            extractor.outputStream.use { output -> input.copyTo(output) }
        }
        val extractorCode = extractor.waitFor()
        val rootCode = rootTar.waitFor()
        // Sockets/pipes make tar exit non-zero ("unknown file type") even though the
        // data files were extracted; only fail when extraction itself failed.
        if (extractorCode != 0 || (rootCode != 0 && target.list()?.isEmpty() != false)) {
            UbackLog.w(
                "UBack",
                "Root staging failed for $source (su=$rootCode tar=$extractorCode); log=${log.absolutePath}",
            )
            return false
        }
        if (rootCode != 0) {
            UbackLog.w("UBack", "Root staging skipped special files in $source")
        }
        true
    }.onFailure {
        UbackLog.w("UBack", "Root staging crashed for $source: ${it.message}")
    }.getOrDefault(false)
}
