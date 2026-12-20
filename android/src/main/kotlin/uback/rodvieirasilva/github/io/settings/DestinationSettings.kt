package uback.rodvieirasilva.github.io.settings

import org.json.JSONArray
import org.json.JSONObject

/**
 * One backup destination. Credentials never leave the keystore: [password] is
 * only in memory, and [DestinationStore] persists everything else.
 */
data class DestinationSettings(
    val id: String = "primary",
    val name: String = "NAS",
    val enabled: Boolean = true,
    val type: String = "smb_nas",
    val host: String = "",
    val port: Int = 445,
    val share: String = "",
    val basePath: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val parallel: Boolean = false,
) {
    fun isConfigured(): Boolean = host.isNotBlank() && share.isNotBlank()

    /** Public JSON: every field except the password. */
    fun toPublicJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("enabled", enabled)
        .put("type", type)
        .put("host", host)
        .put("port", port)
        .put("share", share)
        .put("base_path", basePath)
        .put("username", username)
        .put("domain", domain)
        .put("parallel", parallel)

    companion object {
        fun fromPublicJson(obj: JSONObject, password: String = ""): DestinationSettings =
            DestinationSettings(
                id = obj.optString("id").takeIf { it.isNotBlank() } ?: "primary",
                name = obj.optString("name"),
                enabled = obj.optBoolean("enabled", true),
                type = obj.optString("type", "smb_nas"),
                host = obj.optString("host"),
                port = obj.optInt("port", 445),
                share = obj.optString("share"),
                basePath = obj.optString("base_path"),
                username = obj.optString("username"),
                password = password,
                domain = obj.optString("domain"),
                parallel = obj.optBoolean("parallel", false),
            )
    }
}

/** Encodes the destination list (without secrets) for SharedPreferences/JSON. */
object DestinationStore {
    fun encode(destinations: List<DestinationSettings>): String =
        JSONArray(destinations.map { it.toPublicJson() }).toString()

    fun decode(raw: String?): List<DestinationSettings> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            (array.opt(index) as? JSONObject)?.let { DestinationSettings.fromPublicJson(it) }
        }
    }

    /** Slug used for ids, keystore aliases and test tags. */
    fun slug(value: String): String = value
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .ifEmpty { "destination" }

    /** A unique id for a new destination, derived from its display name. */
    fun nextId(existingIds: Set<String>, name: String): String {
        val base = slug(name)
        if (base !in existingIds) return base
        var index = 2
        while ("$base-$index" in existingIds) index++
        return "$base-$index"
    }

    fun nextId(existing: List<DestinationSettings>, name: String): String =
        nextId(existing.map { it.id }.toSet(), name)
}
