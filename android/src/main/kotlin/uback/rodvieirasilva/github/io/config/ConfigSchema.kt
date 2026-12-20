package uback.rodvieirasilva.github.io.config

/**
 * Version of the on-device config format. A file written by a newer UBack is
 * skipped instead of being misread by an older parser.
 */
object ConfigSchema {
    const val SUPPORTED_VERSION = 1

    /** Null when the document is readable, else the reason to skip it. */
    fun check(document: Map<String, Any?>): String? {
        val raw = document["schema_version"] ?: return null
        val version = (raw as? Number)?.toInt() ?: raw.toString().toIntOrNull()
            ?: return "schema_version must be an integer, got $raw"
        return if (version > SUPPORTED_VERSION) {
            "schema_version $version is newer than this UBack supports ($SUPPORTED_VERSION)"
        } else {
            null
        }
    }
}
