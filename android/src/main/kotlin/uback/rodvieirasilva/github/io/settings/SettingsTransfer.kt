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
        val dest = state.destination
        val document = JSONObject()
            .put("schema_version", schemaVersion)
            .put("generator", "uback")
            .put(
                "destination",
                JSONObject()
                    .put("type", dest.type)
                    .put("host", dest.host)
                    .put("port", dest.port)
                    .put("share", dest.share)
                    .put("base_path", dest.basePath)
                    .put("username", dest.username)
                    .put("domain", dest.domain)
                    .put("parallel", dest.parallel)
                    .put("password", secretMarker),
            )
            .put("whatsapp_key", secretMarker)
            .put("enabled_sources", JSONArray(state.enabledSources.sorted()))
            .put("mode", state.mode)
            .put("limit_type", state.limitType)
            .put("limit_value", state.limitValue)
            .put("device_folder", state.deviceFolder)
            .put("custom_folders", JSONArray(state.customFolders.map { it.toJson() }))
            .put("selections", JSONArray(state.savedSelections.map { it.toJson() }))
        return document.toString(2)
    }

    /** Merges [raw] over [current]. Returns an error message instead of throwing. */
    fun decode(raw: String, current: AppState): Result<AppState> = runCatching {
        val document = JSONObject(raw)
        val version = document.optInt("schema_version", 0)
        require(version in 1..schemaVersion) { "Unsupported schema version: $version" }
        val dest = document.optJSONObject("destination")
        val destination = if (dest != null) {
            DestinationSettings(
                type = dest.optString("type", current.destination.type),
                host = dest.optString("host", current.destination.host),
                port = dest.optInt("port", current.destination.port),
                share = dest.optString("share", current.destination.share),
                basePath = dest.optString("base_path", current.destination.basePath),
                username = dest.optString("username", current.destination.username),
                // Secrets stay in the keystore.
                password = current.destination.password,
                domain = dest.optString("domain", current.destination.domain),
                parallel = dest.optBoolean("parallel", current.destination.parallel),
            )
        } else {
            current.destination
        }
        val sources = document.optJSONArray("enabled_sources")?.let { array ->
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
        }
        AppState(
            destination = destination,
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
        )
    }
}
