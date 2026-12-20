package uback.rodvieirasilva.github.io.backup

import uback.rodvieirasilva.github.io.discovery.DiscoveredMediaItem

/** Optional cap on a run: oldest N files, N megabytes or the last N days. */
data class BackupLimit(
    val maxFiles: Int? = null,
    val maxBytes: Long? = null,
    val recentDays: Int? = null,
) {
    val isUnlimited: Boolean
        get() = maxFiles == null && maxBytes == null && recentDays == null

    companion object {
        const val TYPE_ALL = "all"
        const val TYPE_FILES = "files"
        const val TYPE_MEGABYTES = "megabytes"
        const val TYPE_RECENT_DAYS = "recentDays"

        val types = listOf(TYPE_ALL, TYPE_FILES, TYPE_MEGABYTES, TYPE_RECENT_DAYS)

        /** Null means unlimited (`all`, or an unknown type). */
        fun from(type: String, value: Int): BackupLimit? = when (type) {
            TYPE_FILES -> BackupLimit(maxFiles = value.coerceAtLeast(1))
            TYPE_MEGABYTES -> BackupLimit(maxBytes = value.coerceAtLeast(1) * 1024L * 1024L)
            TYPE_RECENT_DAYS -> BackupLimit(recentDays = value.coerceAtLeast(1))
            else -> null
        }

        fun unit(type: String): String = when (type) {
            TYPE_FILES -> "files"
            TYPE_MEGABYTES -> "MB"
            TYPE_RECENT_DAYS -> "days"
            else -> ""
        }
    }
}

/**
 * Applies a [BackupLimit] to discovered items, keeping the historic semantics:
 * oldest-first ordering, per-source cap during discovery, MB budget that always
 * keeps at least one file, and a recent-days window that keeps generated
 * snapshots and sorts newest-first.
 */
object BackupPlanner {
    private val oldestFirst = compareBy<DiscoveredMediaItem> { it.createdAtMs }
        .thenBy { it.fileName }
        .thenBy { it.id }

    private val newestFirst = compareByDescending<DiscoveredMediaItem> { it.createdAtMs }
        .thenBy { it.fileName }
        .thenBy { it.id }

    fun plan(
        items: List<DiscoveredMediaItem>,
        limit: BackupLimit?,
        nowMs: Long = System.currentTimeMillis(),
    ): List<DiscoveredMediaItem> {
        if (limit == null || limit.isUnlimited) return items.sortedWith(oldestFirst)

        limit.recentDays?.let { days ->
            if (days <= 0) return emptyList()
            val cutoff = nowMs - days.toLong() * DAY_MS
            return items
                .filter { it.isSnapshot || it.createdAtMs >= cutoff }
                .sortedWith(newestFirst)
        }

        var result = items.sortedWith(oldestFirst)

        limit.maxFiles?.let { cap ->
            if (cap <= 0) return emptyList()
            if (result.size > cap) result = result.take(cap)
        }

        limit.maxBytes?.let { capBytes ->
            if (capBytes <= 0) return emptyList()
            val bounded = mutableListOf<DiscoveredMediaItem>()
            var accumulated = 0L
            for (item in result) {
                if (bounded.isEmpty()) {
                    // Always keep the oldest file so one huge video cannot deadlock.
                    bounded += item
                    accumulated += item.sizeBytes
                    if (accumulated >= capBytes) break
                } else if (accumulated + item.sizeBytes <= capBytes) {
                    bounded += item
                    accumulated += item.sizeBytes
                } else {
                    break
                }
            }
            result = bounded
        }
        return result
    }

    private const val DAY_MS = 24L * 60L * 60L * 1000L
}
