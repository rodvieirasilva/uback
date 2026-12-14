package uback.rodvieirasilva.github.io.settings

import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.discovery.CustomFolderSpec

/**
 * A user-added folder: the native engine already treats any folder as a
 * [CustomFolderSpec], so this is only identity, persistence and mapping.
 */
data class CustomFolderEntry(
    val id: String,
    val slug: String,
    val displayName: String,
    val relativePath: String,
) {
    fun toSpec(): CustomFolderSpec = CustomFolderSpec(
        id = id,
        relativePath = relativePath,
        remoteSubpath = "custom/$slug",
    )

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("slug", slug)
        .put("displayName", displayName)
        .put("relativePath", relativePath)

    companion object {
        /** Normalizes `/sdcard/...` and `/storage/emulated/0/...` to a device-relative path. */
        fun cleanPath(raw: String): String = raw
            .replace('\\', '/')
            .replace(Regex("^/storage/emulated/\\d+/"), "")
            .replace(Regex("^/sdcard/"), "")
            .trim()
            .trim('/')

        fun create(path: String, name: String = ""): CustomFolderEntry? {
            val clean = cleanPath(path)
            if (clean.isEmpty()) return null
            val slug = clean.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .ifEmpty { "folder" }
            val label = name.trim().ifEmpty { clean.split('/').last() }
            return CustomFolderEntry(
                id = "custom.$slug",
                slug = slug,
                displayName = label,
                relativePath = clean,
            )
        }

        fun fromJson(raw: JSONObject): CustomFolderEntry? {
            val id = raw.optString("id").trim()
            val rel = cleanPath(raw.optString("relativePath"))
            if (id.isEmpty() || rel.isEmpty()) return null
            return CustomFolderEntry(
                id = id,
                slug = raw.optString("slug").ifBlank { id.removePrefix("custom.") },
                displayName = raw.optString("displayName").ifBlank { rel.split('/').last() },
                relativePath = rel,
            )
        }

        fun encodeList(folders: List<CustomFolderEntry>): String =
            JSONArray(folders.map { it.toJson() }).toString()

        fun decodeList(raw: String?): List<CustomFolderEntry> {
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
