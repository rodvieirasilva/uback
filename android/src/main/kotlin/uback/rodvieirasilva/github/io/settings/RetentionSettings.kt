package uback.rodvieirasilva.github.io.settings

import org.json.JSONObject

/**
 * How many timestamped snapshots to keep per source folder on each destination.
 *
 * Only snapshot sources are pruned (root services, chat databases,
 * contacts/SMS/call-log exports and custom snapshot folders); media keeps its
 * YYYY/MM layout. Identical snapshots are never re-copied, so the quota counts
 * distinct history, not repeated exports.
 */
object RetentionSettings {
    const val SERVICES = "services"
    const val WHATSAPP = "whatsapp"
    const val CONTACTS = "contacts"
    const val SMS = "sms"
    const val CALL_LOGS = "callLogs"
    const val OTHER = "other"

    /** Choices offered in Settings (0 = keep everything, never prune). */
    val options: List<Int> = listOf(0, 1, 2, 3, 5, 10, 20, 50)

    val defaults: Map<String, Int> = mapOf(
        SERVICES to 5,
        WHATSAPP to 5,
        CONTACTS to 10,
        SMS to 10,
        CALL_LOGS to 10,
        // Unknown/custom snapshot folders are never pruned until the user opts in.
        OTHER to 0,
    )

    /** Labels, in display order. */
    val rows: List<Pair<String, String>> = listOf(
        SERVICES to "Services (root folders)",
        WHATSAPP to "WhatsApp databases",
        CONTACTS to "Contacts",
        SMS to "SMS",
        CALL_LOGS to "Call logs",
        OTHER to "Other snapshot sources",
    )

    /** Fills missing keys with the defaults and clamps every value to >= 0. */
    fun normalize(values: Map<String, Int>): Map<String, Int> =
        defaults.mapValues { (key, fallback) -> (values[key] ?: fallback).coerceAtLeast(0) }

    fun encode(values: Map<String, Int>): String = JSONObject(normalize(values)).toString()

    fun decode(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return defaults
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return defaults
        val values = obj.keys().asSequence().associateWith { obj.optInt(it, defaults[it] ?: 1) }
        return normalize(values)
    }
}
