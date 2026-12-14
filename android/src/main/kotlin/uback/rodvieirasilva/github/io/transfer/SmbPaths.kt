package uback.rodvieirasilva.github.io.transfer

/** Path and buffer helpers for the SMB transfer client. */
    const val MIN_BUFFER_SIZE = 64 * 1024            // 64 KB for small files (< 256 KB)
    const val MEDIUM_BUFFER_SIZE = 256 * 1024        // 256 KB for medium files (256 KB .. < 8 MB)
    const val LARGE_BUFFER_SIZE = 1024 * 1024        // 1 MB for large files (8 MB .. < 64 MB)
    const val HUGE_BUFFER_SIZE = 4 * 1024 * 1024     // 4 MB for huge files (>= 64 MB, e.g. WhatsApp DBs & 4K videos)

    /**
     * Dynamically selects the optimal SMB2 / disk I/O chunk buffer size for [fileSizeBytes].
     */
    fun selectDynamicBufferSize(fileSizeBytes: Long): Int = when {
        fileSizeBytes >= 64L * 1024L * 1024L -> HUGE_BUFFER_SIZE
        fileSizeBytes >= 8L * 1024L * 1024L -> LARGE_BUFFER_SIZE
        fileSizeBytes >= 256L * 1024L -> MEDIUM_BUFFER_SIZE
        else -> MIN_BUFFER_SIZE
    }

    fun normalizeSmbPath(path: String): String = path
        .replace('/', '\\')
        .split('\\')
        .filter { it.isNotBlank() }
        .joinToString("\\")

    fun joinSmbPath(dir: String, name: String): String =
        if (dir.isBlank()) name else "$dir\\$name"

    fun disambiguateFileName(fileName: String, shortHash: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0 && dot < fileName.length - 1) {
            "${fileName.substring(0, dot)}_$shortHash${fileName.substring(dot)}"
        } else {
            "${fileName}_$shortHash"
        }
    }

    internal fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
