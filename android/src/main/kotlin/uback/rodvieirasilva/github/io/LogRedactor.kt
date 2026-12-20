package uback.rodvieirasilva.github.io

/**
 * Masks credentials before a log line reaches a file or a shared report.
 * Logcat keeps the raw line for local debugging; exported logs never do.
 */
object LogRedactor {

    private val ASSIGNMENT = Regex(
        "(?i)(password|passwd|secret|token|api[ _-]?hash|backup[ _-]?key|authorization)" +
            "(\\s*[=:]\\s*)(\"[^\"]*\"|'[^']*'|\\S+)",
    )
    private val SMBIOS_URI = Regex("(?i)(smb://[^/:\\s]+:)([^@/\\s]+)(@)")
    private val LONG_HEX = Regex("\\b[0-9a-fA-F]{32,}\\b")

    fun redact(message: String): String = message
        .let { ASSIGNMENT.replace(it) { m -> "${m.groupValues[1]}${m.groupValues[2]}<redacted>" } }
        .let { SMBIOS_URI.replace(it) { m -> "${m.groupValues[1]}<redacted>${m.groupValues[3]}" } }
        .let { LONG_HEX.replace(it, "<redacted>") }
}
