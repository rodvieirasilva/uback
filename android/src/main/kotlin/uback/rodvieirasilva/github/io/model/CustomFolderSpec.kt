package uback.rodvieirasilva.github.io.model

/** One user-configured backup folder, with its filters and destination layout. */
data class CustomFolderSpec(
    val id: String,
    val relativePath: String,
    val remoteSubpath: String,
    val includePatterns: List<String> = emptyList(),
    val mediaKinds: Set<String> = emptySet(),
    /** Root-only path (e.g. `/data/adb/<service>`), staged through `su` before discovery. */
    val rootBacked: Boolean = false,
    /** Include dot-files/dot-folders (e.g. `.env`, `.ssh`) while walking this folder. */
    val includeHidden: Boolean = false,
    /**
     * Root-backed sources go to a timestamped snapshot folder per run by
     * default; `false` mirrors the source tree at a stable path, so a re-run
     * only uploads new files (the transfer client skips verified ones).
     */
    val snapshot: Boolean = true,
    /** Single-file exporter: [relativePath] is its parent and only the file is staged. */
    val fileSource: Boolean = false,
    /**
     * Destination layout: `date` (default media YYYY/MM), `mirror`, `snapshot`,
     * `flat` or `template`. See `uback.rodvieirasilva.github.io.transfer.RemoteFormatter`.
     */
    val formatter: String = "",
    /** Used when [formatter] is `template`, e.g. `{destination}/{name}`. */
    val template: String = "",
    /** Snapshot keep override for this source (null = the type default). */
    val retention: Int? = null,
) {
    val normalizedRelativePath: String = relativePath
        .replace('\\', '/')
        .replace(Regex("^/storage/emulated/\\d+/"), "")
        .replace(Regex("^/sdcard/"), "")
        .trim('/')
        .lowercase()

    /** Optional media kind filter (`image`, `video`, `audio`, `document`, `other`). */
    fun acceptsKind(fileKind: String): Boolean = mediaKinds.isEmpty() || mediaKinds.contains(fileKind)

    /** Whether [fileName] passes this folder's optional include filter (globs like `*.mp4`). */
    fun accepts(fileName: String): Boolean {
        if (includePatterns.isEmpty()) return true
        return includePatterns.any { pattern ->
            val regex = globToRegex(pattern)
            regex != null && regex.matches(fileName)
        }
    }

    companion object {
        private val regexCache = java.util.concurrent.ConcurrentHashMap<String, Regex?>()

        private fun globToRegex(pattern: String): Regex? {
            val trimmed = pattern.trim()
            if (trimmed.isEmpty()) return null
            return regexCache.getOrPut(trimmed) {
                val sb = StringBuilder("^")
                for (ch in trimmed) {
                    when (ch) {
                        '*' -> sb.append(".*")
                        '?' -> sb.append('.')
                        else -> sb.append(Regex.escape(ch.toString()))
                    }
                }
                sb.append('$')
                runCatching { Regex(sb.toString(), RegexOption.IGNORE_CASE) }.getOrNull()
            }
        }

        fun fromMap(map: Map<*, *>): CustomFolderSpec? {
            val id = (map["id"] as? String)?.trim().orEmpty()
            val rel = (map["relativePath"] as? String)?.trim().orEmpty()
            if (id.isEmpty() || rel.isEmpty()) return null
            val slug = (map["slug"] as? String)?.trim().takeIf { !it.isNullOrEmpty() }
                ?: id.removePrefix("custom.").ifBlank { "folder" }
            val configuredSubpath = (map["remoteSubpath"] as? String)?.trim().orEmpty()
            val remoteSubpath = if (configuredSubpath.isNotEmpty()) {
                configuredSubpath
                    .replace('\\', '/')
                    .split('/')
                    .filter { it.isNotEmpty() && it != "." && it != ".." }
                    .joinToString("/")
            } else {
                "custom/$slug"
            }
            val patterns = (map["includePatterns"] as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.takeIf { p -> p.isNotEmpty() } }
                ?: emptyList()
            val kinds = (map["mediaKinds"] as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.lowercase()?.takeIf { k -> k.isNotEmpty() } }
                ?.toSet()
                ?: emptySet()
            return CustomFolderSpec(
                id = id,
                relativePath = rel,
                remoteSubpath = remoteSubpath.ifEmpty { "custom/$slug" },
                includePatterns = patterns,
                mediaKinds = kinds,
                rootBacked = map["rootBacked"] == true,
                includeHidden = map["includeHidden"] == true,
                snapshot = map["snapshot"] != false,
                fileSource = map["fileSource"] == true,
                formatter = (map["formatter"] as? String)?.trim()?.lowercase().orEmpty(),
                template = (map["template"] as? String)?.trim().orEmpty(),
                retention = (map["retention"] as? Number)?.toInt()?.coerceAtLeast(0),
            )
        }
    }
}
