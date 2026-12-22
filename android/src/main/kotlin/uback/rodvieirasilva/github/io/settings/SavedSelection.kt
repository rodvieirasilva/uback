package uback.rodvieirasilva.github.io.settings

import org.json.JSONArray
import org.json.JSONObject

/** A named set of enabled sources that can be re-applied from Settings. */
data class SavedSelection(
    val id: String,
    val name: String,
    val sourceIds: Set<String>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("sources", JSONArray(sourceIds.sorted()))

    companion object {
        fun create(name: String, sourceIds: Set<String>): SavedSelection? {
            val clean = name.trim()
            if (clean.isEmpty() || sourceIds.isEmpty()) return null
            val slug = clean.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .ifEmpty { "selection" }
            return SavedSelection(id = "sel.$slug", name = clean, sourceIds = sourceIds)
        }

        /** Adds [selection], replacing any earlier entry with the same id. */
        fun upsert(selections: List<SavedSelection>, selection: SavedSelection): List<SavedSelection> =
            selections.filterNot { it.id == selection.id } + selection

        fun fromJson(raw: JSONObject): SavedSelection? {
            val id = raw.optString("id").trim()
            val name = raw.optString("name").trim()
            val sources = raw.optJSONArray("sources") ?: JSONArray()
            val ids = (0 until sources.length())
                .mapNotNull { index -> sources.optString(index).takeIf { it.isNotBlank() } }
                .toSet()
            if (id.isEmpty() || name.isEmpty() || ids.isEmpty()) return null
            return SavedSelection(id = id, name = name, sourceIds = ids)
        }

        fun encodeList(selections: List<SavedSelection>): String =
            JSONArray(selections.map { it.toJson() }).toString()

        fun decodeList(raw: String?): List<SavedSelection> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(raw)
                (0 until array.length()).mapNotNull { index ->
                    (array.opt(index) as? JSONObject)?.let(::fromJson)
                }
            }.getOrDefault(emptyList())
        }
    }
}
