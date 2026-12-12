package uback.rodvieirasilva.github.io

import org.json.JSONArray
import org.json.JSONObject

/**
 * Immutable `uback.schedule.v1` payload: everything [BackupSchedulerWorker] needs to run a
 * backup without a Flutter engine, sealed at rest by [ScheduleConfigStore].
 *
 * Never logged, never returned to Dart, never placed in WorkManager input data.
 */
data class ScheduleConfig(
    val schemaVersion: Int = SCHEMA_VERSION,
    val enabled: Boolean = false,
    val intervalMinutes: Int = 60,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val homeSsid: String? = null,
    val batteryFloorPercent: Int = 20,
    val maxRunMinutes: Int = 30,
    val batchLimit: Int = 200,
    val galleryAutoSync: Boolean = false,
    val sourcePreset: String = "current",
    val enabledSourceIds: Set<String> = emptySet(),
    val mode: String = "copy",
    val destinationType: String = "smb_nas",
    val host: String = "",
    val port: Int = 445,
    val share: String = "",
    val basePath: String = "",
    val domain: String = "",
    val username: String = "",
    val password: String = "",
    val whatsappKey: String? = null,
    val deviceFolder: String = "android",
    val customFolders: List<CustomFolderSpec> = emptyList(),
    val savedAtMs: Long = 0L,
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && share.isNotBlank()

    fun toSmbConfig(): SmbConnectionConfig = SmbConnectionConfig(
        host = host,
        port = port,
        share = share,
        basePath = basePath,
        username = username,
        password = password,
        domain = domain,
    )

    fun toS3Config(): S3BackupClient.S3Config = S3BackupClient.S3Config(
        endpoint = host,
        region = domain.ifBlank { "us-east-1" },
        bucket = share,
        prefix = basePath,
        accessKey = username,
        secretKey = password,
    )

    fun toJson(): JSONObject {
        val root = JSONObject()
            .put("schemaVersion", schemaVersion)
            .put("enabled", enabled)
            .put("intervalMinutes", intervalMinutes)
            .put("wifiOnly", wifiOnly)
            .put("chargingOnly", chargingOnly)
            .put("homeSsid", homeSsid ?: "")
            .put("batteryFloorPercent", batteryFloorPercent)
            .put("maxRunMinutes", maxRunMinutes)
            .put("batchLimit", batchLimit)
            .put("galleryAutoSync", galleryAutoSync)
            .put("sourcePreset", sourcePreset)
            .put("enabledSourceIds", JSONArray(enabledSourceIds.toList()))
            .put("mode", mode)
            .put("destinationType", destinationType)
            .put("host", host)
            .put("port", port)
            .put("share", share)
            .put("basePath", basePath)
            .put("domain", domain)
            .put("username", username)
            .put("password", password)
            .put("whatsappKey", whatsappKey ?: "")
            .put("deviceFolder", deviceFolder)
            .put("savedAtMs", savedAtMs)
        val folders = JSONArray()
        customFolders.forEach { folders.put(it.toJson()) }
        root.put("customFolders", folders)
        return root
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val MIN_INTERVAL_MINUTES = 15

        /** Maps the MethodChannel payload plus already-parsed custom folders. */
        fun fromMap(map: Map<*, *>, customFolders: List<CustomFolderSpec>): ScheduleConfig =
            ScheduleConfig(
                enabled = map["enabled"] as? Boolean ?: false,
                intervalMinutes = ((map["intervalMinutes"] as? Number)?.toInt() ?: 60)
                    .coerceAtLeast(MIN_INTERVAL_MINUTES),
                wifiOnly = map["wifiOnly"] as? Boolean ?: true,
                chargingOnly = map["chargingOnly"] as? Boolean ?: false,
                homeSsid = (map["homeSsid"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                batteryFloorPercent = ((map["batteryFloorPercent"] as? Number)?.toInt() ?: 20)
                    .coerceIn(0, 100),
                maxRunMinutes = ((map["maxRunMinutes"] as? Number)?.toInt() ?: 30)
                    .coerceAtLeast(1),
                batchLimit = ((map["batchLimit"] as? Number)?.toInt() ?: 200)
                    .coerceAtLeast(1),
                galleryAutoSync = map["galleryAutoSync"] as? Boolean ?: false,
                sourcePreset = (map["sourcePreset"] as? String)?.trim().orEmpty()
                    .ifEmpty { "current" },
                enabledSourceIds = (map["enabledSourceIds"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.toSet()
                    ?: emptySet(),
                mode = "copy",
                destinationType = (map["destinationType"] as? String) ?: "smb_nas",
                host = (map["host"] as? String)?.trim().orEmpty(),
                port = (map["port"] as? Number)?.toInt() ?: 445,
                share = (map["share"] as? String)?.trim().orEmpty(),
                basePath = (map["basePath"] as? String)?.trim().orEmpty(),
                domain = (map["domain"] as? String)?.trim().orEmpty(),
                username = (map["username"] as? String)?.trim().orEmpty(),
                password = map["password"] as? String ?: "",
                whatsappKey = (map["whatsappKey"] as? String)?.trim()
                    ?.takeIf { it.isNotEmpty() },
                deviceFolder = (map["deviceFolder"] as? String)?.trim()
                    ?.takeIf { it.isNotEmpty() } ?: "android",
                customFolders = customFolders,
                savedAtMs = System.currentTimeMillis(),
            )

        fun fromJson(raw: String): ScheduleConfig? {
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            val ids = root.optJSONArray("enabledSourceIds")?.toStringList()?.toSet() ?: emptySet()
            val folders = root.optJSONArray("customFolders")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let(::customFolderFromJson)
                }
            } ?: emptyList()
            return ScheduleConfig(
                schemaVersion = root.optInt("schemaVersion", SCHEMA_VERSION),
                enabled = root.optBoolean("enabled", false),
                intervalMinutes = root.optInt("intervalMinutes", 60),
                wifiOnly = root.optBoolean("wifiOnly", true),
                chargingOnly = root.optBoolean("chargingOnly", false),
                homeSsid = root.optString("homeSsid").takeIf { it.isNotBlank() },
                batteryFloorPercent = root.optInt("batteryFloorPercent", 20),
                maxRunMinutes = root.optInt("maxRunMinutes", 30),
                batchLimit = root.optInt("batchLimit", 200),
                galleryAutoSync = root.optBoolean("galleryAutoSync", false),
                sourcePreset = root.optString("sourcePreset", "current"),
                enabledSourceIds = ids,
                mode = root.optString("mode", "copy"),
                destinationType = root.optString("destinationType", "smb_nas"),
                host = root.optString("host"),
                port = root.optInt("port", 445),
                share = root.optString("share"),
                basePath = root.optString("basePath"),
                domain = root.optString("domain"),
                username = root.optString("username"),
                password = root.optString("password"),
                whatsappKey = root.optString("whatsappKey").takeIf { it.isNotBlank() },
                deviceFolder = root.optString("deviceFolder", "android"),
                customFolders = folders,
                savedAtMs = root.optLong("savedAtMs", 0L),
            )
        }
    }
}

fun JSONArray.toStringList(): List<String> =
    (0 until length()).mapNotNull { i -> optString(i).takeIf { it.isNotBlank() } }

private fun customFolderFromJson(obj: JSONObject): CustomFolderSpec? = CustomFolderSpec.fromMap(
    mapOf(
        "id" to obj.optString("id"),
        "relativePath" to obj.optString("relativePath"),
        "remoteSubpath" to obj.optString("remoteSubpath"),
        "includePatterns" to (obj.optJSONArray("includePatterns")?.toStringList() ?: emptyList<String>()),
        "mediaKinds" to (obj.optJSONArray("mediaKinds")?.toStringList() ?: emptyList<String>()),
        "rootBacked" to obj.optBoolean("rootBacked", false),
        "includeHidden" to obj.optBoolean("includeHidden", false),
    ),
)

private fun CustomFolderSpec.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("relativePath", relativePath)
    .put("remoteSubpath", remoteSubpath)
    .put("includePatterns", JSONArray(includePatterns))
    .put("mediaKinds", JSONArray(mediaKinds.toList()))
    .put("rootBacked", rootBacked)
    .put("includeHidden", includeHidden)
