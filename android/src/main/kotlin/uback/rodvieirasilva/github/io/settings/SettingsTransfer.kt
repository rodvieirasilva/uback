package uback.rodvieirasilva.github.io.settings

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON export/import of the runtime settings. Secrets are never written: the
 * file carries a marker, and an import keeps the current keystore values.
 */
object SettingsTransfer {
    const val schemaVersion = 1
    const val secretMarker = "keystore"

    fun encode(state: AppState): String {
        val destinations = JSONArray(
            state.destinations.map { it.toPublicJson().put("password", secretMarker) },
        )
        val document = JSONObject()
            .put("schema_version", schemaVersion)
            .put("generator", "uback")
            .put("destinations", destinations)
            // Kept for files written before the multi-destination migration.
            .put("destination", state.destination.toPublicJson().put("password", secretMarker))
            .put("whatsapp_key", secretMarker)
            .put("enabled_sources", JSONArray(state.enabledSources.sorted()))
            .put("mode", state.mode)
            .put("limit_type", state.limitType)
            .put("limit_value", state.limitValue)
            .put("device_folder", state.deviceFolder)
            .put("custom_folders", JSONArray(state.customFolders.map { it.toJson() }))
            .put("selections", JSONArray(state.savedSelections.map { it.toJson() }))
            .put("retention", JSONObject(RetentionSettings.normalize(state.retention)))
            // null means "not customised": keep it explicit so an import can
            // reset the tree expansion instead of silently keeping the old one.
            .put("expanded_sources", state.expandedSources?.let { JSONArray(it.sorted()) } ?: JSONObject.NULL)
        return document.toString(2)
    }

    /** Merges [raw] over [current]. Returns an error message instead of throwing. */
    fun decode(raw: String, current: AppState): Result<AppState> = runCatching {
        val document = JSONObject(raw)
        val version = document.optInt("schema_version", 0)
        require(version in 1..schemaVersion) { "Unsupported schema version: $version" }
        val sources = document.optJSONArray("enabled_sources")?.let { array ->
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
        }
        AppState(
            destinations = decodeDestinations(document, current),
            whatsappKey = current.whatsappKey,
            enabledSources = sources ?: current.enabledSources,
            mode = document.optString("mode", current.mode).takeIf { it == "copy" || it == "crop" } ?: current.mode,
            limitType = document.optString("limit_type", current.limitType).takeIf { it == "all" || it == "files" } ?: current.limitType,
            limitValue = document.optInt("limit_value", current.limitValue).coerceAtLeast(0),
            deviceFolder = document.optString("device_folder", current.deviceFolder),
            customFolders = document.optJSONArray("custom_folders")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    (array.opt(index) as? JSONObject)?.let(CustomFolderEntry::fromJson)
                }
            } ?: current.customFolders,
            savedSelections = document.optJSONArray("selections")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    (array.opt(index) as? JSONObject)?.let(SavedSelection::fromJson)
                }
            } ?: current.savedSelections,
            retention = document.optJSONObject("retention")?.let { obj ->
                RetentionSettings.normalize(
                    obj.keys().asSequence().associateWith { obj.optInt(it, 1) },
                )
            } ?: current.retention,
            expandedSources = when {
                !document.has("expanded_sources") -> current.expandedSources
                document.isNull("expanded_sources") -> null
                else -> document.optJSONArray("expanded_sources")?.let { array ->
                    (0 until array.length())
                        .mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                        .toSet()
                } ?: current.expandedSources
            },
        )
    }

    private fun decodeDestinations(document: JSONObject, current: AppState): List<DestinationSettings> {
        val imported = document.optJSONArray("destinations")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                (array.opt(index) as? JSONObject)?.let { obj ->
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: "primary"
                    val password = current.destinations.firstOrNull { it.id == id }?.password.orEmpty()
                    DestinationSettings.fromPublicJson(obj, password = password)
                }
            }
        }
        if (!imported.isNullOrEmpty()) return imported

        // Legacy documents carried one destination object.
        val legacy = document.optJSONObject("destination") ?: return current.destinations
        val base = current.destination
        val merged = base.copy(
            type = legacy.optString("type", base.type),
            host = legacy.optString("host", base.host),
            port = legacy.optInt("port", base.port),
            share = legacy.optString("share", base.share),
            basePath = legacy.optString("base_path", base.basePath),
            username = legacy.optString("username", base.username),
            // Secrets stay in the keystore.
            password = base.password,
            domain = legacy.optString("domain", base.domain),
            parallel = legacy.optBoolean("parallel", base.parallel),
        )
        return listOf(merged) + current.destinations.filter { it.id != base.id }
    }
}
