package uback.rodvieirasilva.github.io.settings

import org.json.JSONArray
import org.json.JSONObject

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
