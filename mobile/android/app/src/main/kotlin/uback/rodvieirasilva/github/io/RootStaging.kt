package uback.rodvieirasilva.github.io

import android.content.Context
import java.io.File

/**
 * Materializes root-only source folders (e.g. `/data/adb` services) into the app cache.
 *
 * `su` streams a tar archive as root and the app process extracts it, so staged files keep
 * the app's uid/SELinux label: they stay readable for the transfer and deletable after the
 * verified upload (`isSnapshot`). Nothing is staged when no folder requests root access.
 */
object RootStaging {
    data class Staged(
        val folders: List<CustomFolderSpec>,
        val stagedRoots: List<String>,
    )

    fun stage(context: Context, folders: List<CustomFolderSpec>): Staged {
        val rootFolders = folders.filter { it.rootBacked }
        if (rootFolders.isEmpty()) return Staged(folders, emptyList())

        val base = File(context.cacheDir, "root_stage")
        base.deleteRecursively()
        if (!base.mkdirs()) return Staged(folders.filterNot { it.rootBacked }, emptyList())
        val log = File(base, "stage.log")

        val stagedById = mutableMapOf<String, String>()
        for (folder in rootFolders) {
            val target = File(base, folder.id.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            target.mkdirs()
            if (extract(folder.relativePath, target, log)) {
                stagedById[folder.id] = target.absolutePath
            } else {
                target.deleteRecursively()
            }
        }

        val adjusted = folders.mapNotNull { folder ->
            if (!folder.rootBacked) return@mapNotNull folder
            stagedById[folder.id]?.let { staged ->
                folder.copy(relativePath = staged, rootBacked = false)
            }
        }
        return Staged(adjusted, stagedById.values.toList())
    }

    /** Quotes a path for the root shell (single quotes with `'\''` escaping). */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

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

    private fun extract(source: String, target: File, log: File): Boolean = runCatching {
        val rootTar = ProcessBuilder("su", "-c", "tar -cf - -C ${shellQuote(source)} .")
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
