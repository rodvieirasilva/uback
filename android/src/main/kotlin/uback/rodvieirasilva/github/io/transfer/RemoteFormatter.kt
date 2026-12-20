package uback.rodvieirasilva.github.io.transfer

/**
 * Destination layout for one backed-up file. `date` (the default) keeps the
 * media YYYY/MM layout; the others return an explicit remote directory.
 *
 * Template tokens: `{destination}`, `{relpath}`, `{source_id}`, `{name}`,
 * `{ext}`, `{yyyy}`, `{MM}`, `{dd}`, `{stamp}`.
 */
object RemoteFormatter {
    const val DATE = "date"
    const val MIRROR = "mirror"
    const val SNAPSHOT = "snapshot"
    const val FLAT = "flat"
    const val TEMPLATE = "template"

    val types = listOf(DATE, MIRROR, SNAPSHOT, FLAT, TEMPLATE)

    /**
     * Remote directory relative to the device folder, or null to keep the
     * default media layout.
     */
    fun resolve(
        formatter: String,
        template: String,
        destination: String,
        relativeDir: String,
        stamp: String,
        tokens: Map<String, String> = emptyMap(),
    ): String? {
        val dest = destination.trim('/')
        return when (formatter.trim().lowercase()) {
            "", DATE -> null
            FLAT -> dest
            MIRROR -> join(dest, relativeDir)
            SNAPSHOT -> join(dest, stamp, relativeDir)
            TEMPLATE -> format(
                template,
                tokens + mapOf(
                    "destination" to dest,
                    "relpath" to relativeDir,
                    "stamp" to stamp,
                ),
            )
            else -> null
        }
    }

    /** Replaces `{token}` placeholders and normalizes the separators. */
    fun format(template: String, tokens: Map<String, String>): String {
        var out = template
        for ((key, value) in tokens) {
            out = out.replace("{$key}", value)
        }
        return out
            .replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")
    }

    private fun join(vararg parts: String): String = parts
        .flatMap { it.replace('\\', '/').split('/') }
        .filter { it.isNotBlank() }
        .joinToString("/")
}
