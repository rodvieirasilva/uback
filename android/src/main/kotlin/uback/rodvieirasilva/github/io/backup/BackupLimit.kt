package uback.rodvieirasilva.github.io.backup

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
