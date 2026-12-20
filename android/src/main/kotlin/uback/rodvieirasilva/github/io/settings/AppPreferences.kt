package uback.rodvieirasilva.github.io.settings

import android.content.Context
import java.io.File
import uback.rodvieirasilva.github.io.config.SourceConfig
import uback.rodvieirasilva.github.io.config.SourceConfigFiles
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import org.json.JSONArray

data class DestinationSettings(
    val type: String = "smb_nas",
    val host: String = "",
    val port: Int = 445,
    val share: String = "",
    val basePath: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val parallel: Boolean = false,
)

data class AppState(
    val destination: DestinationSettings = DestinationSettings(),
    val whatsappKey: String = "",
    val enabledSources: Set<String> = SourceCatalog.enabledByDefaultIds,
    val mode: String = "copy",
    val limitType: String = "all",
    val limitValue: Int = 200,
    val deviceFolder: String = "",
    val customFolders: List<CustomFolderEntry> = emptyList(),
    val savedSelections: List<SavedSelection> = emptyList(),
)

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

    fun load(): AppState {
        val fallback = defaultsDestination()
        return AppState(
        destination = DestinationSettings(
            type = saved(KEY_DEST_TYPE) ?: fallback.type,
            host = saved(KEY_HOST) ?: fallback.host,
            port = prefs.getInt(KEY_PORT, fallback.port),
            share = saved(KEY_SHARE) ?: fallback.share,
            basePath = prefs.getString(KEY_BASE_PATH, null) ?: fallback.basePath,
            username = saved(KEY_USER) ?: fallback.username,
            password = secrets.get(SECRET_PASSWORD).ifEmpty { fallback.password },
            domain = prefs.getString(KEY_DOMAIN, null) ?: fallback.domain,
            parallel = prefs.getBoolean(KEY_PARALLEL, fallback.parallel),
        ),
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
    )
    }

    private fun saved(key: String): String? =
        prefs.getString(key, null)?.takeIf { it.isNotBlank() }

    /**
     * Compile-time destination: `[[destinations]]` (the modern config) first,
     * then the flat legacy SMB keys.
     */
    private fun defaultsDestination(): DestinationSettings {
        val declared = defaults["UBACK_DESTINATIONS"]
        if (!declared.isNullOrBlank()) {
            val first = runCatching { JSONArray(declared).optJSONObject(0) }.getOrNull()
            if (first != null) {
                return DestinationSettings(
                    type = first.optString("type", "smb_nas"),
                    host = first.optString("host"),
                    port = first.optInt("port", 445),
                    share = first.optString("share"),
                    basePath = first.optString("basePath"),
                    username = first.optString("username"),
                    password = first.optString("password"),
                    domain = first.optString("domain"),
                    parallel = first.optBoolean("parallelEnabled", false),
                )
            }
        }
        return DestinationSettings(
            type = defaults["UBACK_DESTINATION_TYPE"] ?: "smb_nas",
            host = defaults["UBACK_SMB_HOST"] ?: "",
            port = defaults["UBACK_SMB_PORT"]?.toIntOrNull() ?: 445,
            share = defaults["UBACK_SMB_SHARE"] ?: "",
            basePath = defaults["UBACK_SMB_BASE_PATH"] ?: "",
            username = defaults["UBACK_SMB_USERNAME"] ?: "",
            password = defaults["UBACK_SMB_PASSWORD"] ?: "",
            domain = defaults["UBACK_SMB_DOMAIN"] ?: "",
            parallel = defaults["UBACK_SMB_PARALLEL"]?.toBooleanStrictOrNull() ?: false,
        )
    }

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
        val dest = state.destination
        prefs.edit()
            .putString(KEY_DEST_TYPE, dest.type)
            .putString(KEY_HOST, dest.host)
            .putInt(KEY_PORT, dest.port)
            .putString(KEY_SHARE, dest.share)
            .putString(KEY_BASE_PATH, dest.basePath)
            .putString(KEY_USER, dest.username)
            .putString(KEY_DOMAIN, dest.domain)
            .putBoolean(KEY_PARALLEL, dest.parallel)
            .putStringSet(KEY_SOURCES, state.enabledSources)
            .putString(KEY_MODE, state.mode)
            .putString(KEY_LIMIT_TYPE, state.limitType)
            .putInt(KEY_LIMIT_VALUE, state.limitValue)
            .putString(KEY_DEVICE_FOLDER, state.deviceFolder)
            .putString(KEY_CUSTOM_FOLDERS, CustomFolderEntry.encodeList(state.customFolders))
            .putString(KEY_SELECTIONS, SavedSelection.encodeList(state.savedSelections))
            .apply()
        secrets.put(SECRET_PASSWORD, dest.password)
        secrets.put(SECRET_WHATSAPP_KEY, state.whatsappKey)
    }

    private companion object {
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
        const val SECRET_PASSWORD = "dest.password"
        const val SECRET_WHATSAPP_KEY = "whatsapp.key"
        const val KEY_TG_API_ID = "telegram.apiId"
        const val SECRET_TG_API_HASH = "telegram.apiHash"
    }
}
