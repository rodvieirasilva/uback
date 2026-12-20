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
    /** Optional file-name globs (`*.mp4`, `IMG_*`); empty = every file. */
    val includePatterns: List<String> = emptyList(),
    /** Include dot-files/dot-folders while walking this folder. */
    val includeHidden: Boolean = false,
    /** Timestamped snapshot per run (true) or a stable mirrored path (false). */
    val snapshot: Boolean = true,
    /** Remote layout: "", date, mirror, snapshot, flat or template. */
    val formatter: String = "",
    /** Used when [formatter] is `template`. */
    val template: String = "",
    /** Snapshot keep override for this source (null = the type default). */
    val retention: Int? = null,
) {
    fun toSpec(): CustomFolderSpec = CustomFolderSpec(
        id = id,
        relativePath = relativePath,
        remoteSubpath = "custom/$slug",
        includePatterns = includePatterns,
        includeHidden = includeHidden,
        snapshot = snapshot,
        formatter = formatter,
        template = template,
        retention = retention,
    )

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("slug", slug)
        .put("displayName", displayName)
        .put("relativePath", relativePath)
        .put("includePatterns", JSONArray(includePatterns))
        .put("includeHidden", includeHidden)
        .put("snapshot", snapshot)
        .put("formatter", formatter)
        .put("template", template)
        .apply { retention?.let { put("retention", it) } }

    companion object {
        /** Parses a comma-separated glob list (`*.mp4, IMG_*`) into trimmed patterns. */
        fun parsePatterns(raw: String): List<String> = raw
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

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
                includePatterns = raw.optJSONArray("includePatterns")?.let { array ->
                    (0 until array.length())
                        .mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                } ?: emptyList(),
                includeHidden = raw.optBoolean("includeHidden", false),
                snapshot = raw.optBoolean("snapshot", true),
                formatter = raw.optString("formatter"),
                template = raw.optString("template"),
                retention = if (raw.has("retention")) raw.optInt("retention").coerceAtLeast(0) else null,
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
