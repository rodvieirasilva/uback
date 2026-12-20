package uback.rodvieirasilva.github.io.transfer

import uback.rodvieirasilva.github.io.backup.BackupItemPayload

/**
 * Groups backup items into as few rclone invocations as possible: one per source
 * root, instead of one process per file.
 *
 * Each item has a local path and a remote dir (relative to the share base path).
 * Within a source, the local and remote trees mirror each other, so the longest
 * common directory prefixes of both sides define the invocation roots. Items that
 * do not map cleanly are reported in [unmapped] (the caller falls back to smbj).
 */
object RclonePlanner {
    data class Invocation(
        val localRoot: String,
        val remoteRoot: String,
        val files: List<String>,
    )

    data class Plan(
        val invocations: List<Invocation>,
        val unmapped: List<BackupItemPayload>,
    )

    fun plan(items: List<BackupItemPayload>): Plan {
        val invocations = mutableListOf<Invocation>()
        val unmapped = mutableListOf<BackupItemPayload>()
        for ((_, group) in items.groupBy { it.sourceFolder }) {
            val localPrefix = commonPrefix(group.map { parentDir(it.localPath) })
            val remotePrefix = commonPrefix(
                group.map { (it.remoteDirRel ?: it.sourceFolder).trim('/') },
            )
            val files = mutableListOf<String>()
            var mapped = localPrefix.isNotEmpty() && remotePrefix.isNotEmpty()
            for (item in group) {
                val localRel = relativeToDir(parentDir(item.localPath), localPrefix)
                val remoteRel = relativeToDir(
                    (item.remoteDirRel ?: item.sourceFolder).trim('/'),
                    remotePrefix,
                )
                if (localRel == null || remoteRel == null || localRel != remoteRel) {
                    mapped = false
                    break
                }
                files.add(if (localRel.isEmpty()) item.fileName else "$localRel/${item.fileName}")
            }
            if (mapped) {
                invocations.add(Invocation(localPrefix, remotePrefix, files.sorted()))
            } else {
                unmapped.addAll(group)
            }
        }
        return Plan(invocations, unmapped)
    }

    /** Parent directory of a path, normalized to forward slashes. */
    fun parentDir(path: String): String {
        val norm = path.replace('\\', '/').trimEnd('/')
        val idx = norm.lastIndexOf('/')
        return if (idx <= 0) "" else norm.substring(0, idx)
    }

    /** Longest common directory prefix (whole segments) of [dirs]. */
    fun commonPrefix(dirs: List<String>): String {
        val segments = dirs
            .map { dir -> dir.replace('\\', '/').trim('/').split('/').filter { it.isNotEmpty() } }
        if (segments.isEmpty() || segments.any { it.isEmpty() }) return ""
        val first = segments.first()
        val common = mutableListOf<String>()
        for (i in first.indices) {
            if (segments.all { it.size > i && it[i] == first[i] }) common.add(first[i]) else break
        }
        val prefix = common.joinToString("/")
        // Keep absolute local paths absolute (remote paths stay relative to the share).
        val absolute = dirs.first().replace('\\', '/').startsWith("/")
        return if (absolute && prefix.isNotEmpty()) "/$prefix" else prefix
    }

    /** [pathWithin] expressed relative to [dir] (both normalized), or null when outside. */
    fun relativeToDir(pathWithin: String, dir: String): String? {
        val normPath = pathWithin.replace('\\', '/').trim('/')
        val normDir = dir.replace('\\', '/').trim('/')
        if (normDir.isEmpty()) return normPath
        if (normPath == normDir) return ""
        if (!normPath.startsWith("$normDir/")) return null
        return normPath.removePrefix("$normDir/")
    }
}
