package uback.rodvieirasilva.github.io.settings

import android.content.Context
import java.io.File
import uback.rodvieirasilva.github.io.config.SourceConfig
import uback.rodvieirasilva.github.io.config.SourceConfigFiles
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import org.json.JSONArray

data class AppState(
    /** Every configured destination, in run order. Never empty. */
    val destinations: List<DestinationSettings> = listOf(DestinationSettings()),
    val whatsappKey: String = "",
    val enabledSources: Set<String> = SourceCatalog.enabledByDefaultIds,
    val mode: String = "copy",
    val limitType: String = "all",
    val limitValue: Int = 200,
    val deviceFolder: String = "",
    val customFolders: List<CustomFolderEntry> = emptyList(),
    val savedSelections: List<SavedSelection> = emptyList(),
    /** Snapshots kept per source family, applied to every enabled destination. */
    val retention: Map<String, Int> = RetentionSettings.defaults,
    /**
     * Expanded tree node ids, persisted with the session. `null` means "never
     * customised": the UI then expands the top-level groups.
     */
    val expandedSources: Set<String>? = null,
) {
    /** First enabled destination (or the first one): the primary for schedules. */
    val destination: DestinationSettings
        get() = destinations.firstOrNull { it.enabled }
            ?: destinations.firstOrNull()
            ?: DestinationSettings()

    /** Enabled and fully configured destinations, in list order. */
    val enabledDestinations: List<DestinationSettings>
        get() = destinations.filter { it.enabled && it.isConfigured() }
}

/**
 * The app's runtime settings: non-secrets in SharedPreferences, the NAS
 * password and the WhatsApp key encrypted by [SecretStore].
 */
class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("uback_settings", Context.MODE_PRIVATE)
    private val secrets = SecretStore(context)
    private val defaults = BuildDefaults.load(context)

    // On-device layered config (config.d/*.toml|*.json). Read once per process.
    private val configDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "config.d")
    private val configLoad: SourceConfigFiles.Loaded by lazy { SourceConfigFiles(configDir).load() }
    private val runtimeConfig: SourceConfig by lazy { SourceConfig(configLoad.merged) }

    /** Problems found while loading config.d (skipped files, cycles, ...). */
    val configWarnings: List<String> get() = configLoad.warnings

    val appVersion: String get() = defaults["UBACK_APP_VERSION"] ?: "1.0.0"

    val versionLabel: String
        get() {
            val date = defaults["UBACK_BUILD_DATE"]?.substringBefore('T') ?: ""
            val sha = defaults["UBACK_GIT_SHA"] ?: ""
            return listOf(appVersion, date, sha).filter { it.isNotEmpty() }.joinToString(" • ")
        }

    /** The shipped `[sources]` tree (JSON), if the build injected one. */
    val shippedSourceTree: String get() = defaults["UBACK_SOURCE_TREE"] ?: ""

    /** Compile-time automation defaults from `[schedule]` in config.toml. */
    val homeSsidDefault: String get() = defaults["UBACK_HOME_SSID"] ?: ""
    val wifiOnlyDefault: Boolean
        get() = defaults["UBACK_SCHEDULE_WIFI_ONLY"]?.toBooleanStrictOrNull() ?: true

    fun load(): AppState {
        return AppState(
            destinations = loadDestinations(),
            whatsappKey = whatsappKey(),
            enabledSources = prefs.getStringSet(KEY_SOURCES, null)
                ?: SourceCatalog.enabledByDefaultIds,
            mode = prefs.getString(KEY_MODE, "copy") ?: "copy",
            limitType = prefs.getString(KEY_LIMIT_TYPE, "all") ?: "all",
            limitValue = prefs.getInt(KEY_LIMIT_VALUE, 200),
            deviceFolder = prefs.getString(KEY_DEVICE_FOLDER, null)
                ?: defaults["UBACK_DEVICE_FOLDER"] ?: "",
            customFolders = CustomFolderEntry.decodeList(prefs.getString(KEY_CUSTOM_FOLDERS, null)),
            savedSelections = SavedSelection.decodeList(prefs.getString(KEY_SELECTIONS, null)),
            retention = RetentionSettings.decode(prefs.getString(KEY_RETENTION, null)),
            expandedSources = prefs.getStringSet(KEY_EXPANDED, null)?.toSet(),
        )
    }

    /**
     * The destination list from prefs, with each password read from the
     * keystore. Installs from before the list existed migrate their single
     * destination from the legacy flat keys.
     */
    private fun loadDestinations(): List<DestinationSettings> {
        val stored = DestinationStore.decode(prefs.getString(KEY_DESTINATIONS, null))
        val destinations = when {
            stored.isNotEmpty() -> stored
            // Upgrade path: one destination lived in the flat keys.
            hasLegacyDestination() -> listOf(legacyDestination())
            // Fresh install: every destination declared in the shipped config.
            else -> defaultsDestinations()
        }
        val legacySecret = secrets.get(SECRET_PASSWORD)
        return destinations.mapIndexed { index, dest ->
            val legacy = if (index == 0) legacySecret else ""
            dest.copy(password = secrets.get(secretKey(dest.id)).ifEmpty { legacy })
        }
    }

    private fun hasLegacyDestination(): Boolean =
        prefs.contains(KEY_HOST) || prefs.contains(KEY_SHARE) || prefs.contains(KEY_USER)

    private fun legacyDestination(): DestinationSettings {
        val fallback = defaultsDestinations().firstOrNull() ?: DestinationSettings()
        return fallback.copy(
            type = saved(KEY_DEST_TYPE) ?: fallback.type,
            host = saved(KEY_HOST) ?: fallback.host,
            port = prefs.getInt(KEY_PORT, fallback.port),
            share = saved(KEY_SHARE) ?: fallback.share,
            basePath = prefs.getString(KEY_BASE_PATH, null) ?: fallback.basePath,
            username = saved(KEY_USER) ?: fallback.username,
            domain = prefs.getString(KEY_DOMAIN, null) ?: fallback.domain,
            parallel = prefs.getBoolean(KEY_PARALLEL, fallback.parallel),
        )
    }

    private fun saved(key: String): String? =
        prefs.getString(key, null)?.takeIf { it.isNotBlank() }

    /**
     * Compile-time destinations: `[[destinations]]` (the modern config) first,
     * then the flat legacy SMB keys.
     */
    private fun defaultsDestinations(): List<DestinationSettings> {
        val declared = defaults["UBACK_DESTINATIONS"]
        if (!declared.isNullOrBlank()) {
            val array = runCatching { JSONArray(declared) }.getOrNull()
            val entries = (0 until (array?.length() ?: 0)).mapNotNull { index ->
                array?.optJSONObject(index)?.let { entry ->
                    val name = entry.optString("name").ifBlank { "Destination ${index + 1}" }
                    DestinationSettings(
                        name = name,
                        enabled = entry.optBoolean("enabled", true),
                        type = entry.optString("type", "smb_nas"),
                        host = entry.optString("host"),
                        port = entry.optInt("port", 445),
                        share = entry.optString("share"),
                        basePath = entry.optString("basePath"),
                        username = entry.optString("username"),
                        password = entry.optString("password"),
                        domain = entry.optString("domain"),
                        parallel = entry.optBoolean("parallelEnabled", false),
                    )
                }
            }
            if (entries.isNotEmpty()) {
                // The first declared destination keeps the stable "primary" id;
                // the rest get name-derived unique ids.
                val ids = mutableSetOf("primary")
                return entries.mapIndexed { index, dest ->
                    if (index == 0) {
                        dest.copy(id = "primary")
                    } else {
                        val id = DestinationStore.nextId(ids, dest.name)
                        ids += id
                        dest.copy(id = id)
                    }
                }
            }
        }
        return listOf(
            DestinationSettings(
                type = defaults["UBACK_DESTINATION_TYPE"] ?: "smb_nas",
                host = defaults["UBACK_SMB_HOST"] ?: "",
                port = defaults["UBACK_SMB_PORT"]?.toIntOrNull() ?: 445,
                share = defaults["UBACK_SMB_SHARE"] ?: "",
                basePath = defaults["UBACK_SMB_BASE_PATH"] ?: "",
                username = defaults["UBACK_SMB_USERNAME"] ?: "",
                password = defaults["UBACK_SMB_PASSWORD"] ?: "",
                domain = defaults["UBACK_SMB_DOMAIN"] ?: "",
                parallel = defaults["UBACK_SMB_PARALLEL"]?.toBooleanStrictOrNull() ?: false,
            ),
        )
    }

    private fun secretKey(id: String): String = "dest.$id.password"

    /** config.d `[sources.defaults]` first, then the saved value, then the build default. */
    fun whatsappKey(): String = runtimeConfig.whatsappKey()
        ?: secrets.get(SECRET_WHATSAPP_KEY).ifEmpty { defaults["UBACK_WHATSAPP_KEY"] ?: "" }

    fun telegramApiId(): String =
        runtimeConfig.chatDefault("telegram")["api_id"]?.toString()?.takeIf { it.isNotBlank() }
            ?: prefs.getString(KEY_TG_API_ID, null)
            ?: defaults["UBACK_TELEGRAM_API_ID"] ?: ""

    fun telegramApiHash(): String =
        (runtimeConfig.chatDefault("telegram")["api_hash"] as? String)?.takeIf { it.isNotBlank() }
            ?: secrets.get(SECRET_TG_API_HASH).ifEmpty { defaults["UBACK_TELEGRAM_API_HASH"] ?: "" }

    /**
     * Catalog ids the app should show, in order of precedence: config.d
     * providers, the shipped defaults asset, or the whole catalog.
     */
    fun availableSourceIds(): Set<String>? {
        val catalogIds = SourceCatalog.sources.map { it.id }.toSet()
        val declared = runtimeConfig.declaredIds()
        if (declared.isNotEmpty()) return SourceTreeConfig.availableIds(catalogIds, declared)
        return SourceTreeConfig.availableIds(catalogIds, shippedSourceTree)
    }

    fun saveTelegramCredentials(apiId: String, apiHash: String) {
        prefs.edit().putString(KEY_TG_API_ID, apiId.trim()).apply()
        secrets.put(SECRET_TG_API_HASH, apiHash.trim())
    }

    fun save(state: AppState) {
        val destinations = state.destinations.ifEmpty { listOf(DestinationSettings()) }
        // Read the previous ids before the edit below updates the in-memory map.
        val previousIds = DestinationStore.decode(prefs.getString(KEY_DESTINATIONS, null))
            .map { it.id }
            .toSet()
        val editor = prefs.edit()
            .putString(KEY_DESTINATIONS, DestinationStore.encode(destinations))
            .putString(KEY_RETENTION, RetentionSettings.encode(state.retention))
            .putStringSet(KEY_SOURCES, state.enabledSources)
            .putString(KEY_MODE, state.mode)
            .putString(KEY_LIMIT_TYPE, state.limitType)
            .putInt(KEY_LIMIT_VALUE, state.limitValue)
            .putString(KEY_DEVICE_FOLDER, state.deviceFolder)
            .putString(KEY_CUSTOM_FOLDERS, CustomFolderEntry.encodeList(state.customFolders))
            .putString(KEY_SELECTIONS, SavedSelection.encodeList(state.savedSelections))
        if (state.expandedSources == null) {
            editor.remove(KEY_EXPANDED)
        } else {
            editor.putStringSet(KEY_EXPANDED, state.expandedSources)
        }
        editor.apply()
        // One keystore entry per destination; drop the secrets of removed ones
        // and the legacy single-destination alias once the list is in use.
        (previousIds - destinations.map { it.id }.toSet()).forEach { secrets.put(secretKey(it), "") }
        destinations.forEach { dest -> secrets.put(secretKey(dest.id), dest.password) }
        secrets.put(SECRET_PASSWORD, "")
        secrets.put(SECRET_WHATSAPP_KEY, state.whatsappKey)
    }

    private companion object {
        const val KEY_DESTINATIONS = "dest.list"
        const val KEY_RETENTION = "retention"
        // Legacy single-destination keys, migrated on the next save.
        const val KEY_DEST_TYPE = "dest.type"
        const val KEY_HOST = "dest.host"
        const val KEY_PORT = "dest.port"
        const val KEY_SHARE = "dest.share"
        const val KEY_BASE_PATH = "dest.basePath"
        const val KEY_USER = "dest.username"
        const val KEY_DOMAIN = "dest.domain"
        const val KEY_PARALLEL = "dest.parallel"
        const val KEY_SOURCES = "sources.enabled"
        const val KEY_MODE = "run.mode"
        const val KEY_LIMIT_TYPE = "run.limitType"
        const val KEY_LIMIT_VALUE = "run.limitValue"
        const val KEY_DEVICE_FOLDER = "device.folder"
        const val KEY_CUSTOM_FOLDERS = "sources.customFolders"
        const val KEY_SELECTIONS = "sources.selections"
        const val KEY_EXPANDED = "sources.expanded"
        const val SECRET_PASSWORD = "dest.password"
        const val SECRET_WHATSAPP_KEY = "whatsapp.key"
        const val KEY_TG_API_ID = "telegram.apiId"
        const val SECRET_TG_API_HASH = "telegram.apiHash"
    }
}
