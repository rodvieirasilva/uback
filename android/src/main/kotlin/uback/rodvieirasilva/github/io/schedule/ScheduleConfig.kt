package uback.rodvieirasilva.github.io.schedule

import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.discovery.CustomFolderSpec
import uback.rodvieirasilva.github.io.transfer.S3BackupClient
import uback.rodvieirasilva.github.io.transfer.SmbConnectionConfig

/**
 * Immutable `uback.schedule.v1` payload: everything [BackupSchedulerWorker] needs to run a
 * backup without a Flutter engine, sealed at rest by [ScheduleConfigStore].
 *
 * Never logged, never returned to Dart, never placed in WorkManager input data.
 */
data class ScheduleConfig(
    val schemaVersion: Int = SCHEMA_VERSION,
    val enabled: Boolean = false,
    val schedules: List<ScheduleEntry> = listOf(ScheduleEntry(id = "default")),
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val homeSsid: String? = null,
    val batteryFloorPercent: Int = 20,
    val maxRunMinutes: Int = 30,
    val batchLimit: Int = 200,
    val galleryAutoSync: Boolean = false,
    val sourcePreset: String = "current",
    val enabledSourceIds: Set<String> = emptySet(),
    /** Fixed gallery preset used by the independent gallery mirror job. */
    val gallerySourceIds: Set<String> = emptySet(),
    val mode: String = "copy",
    /** rclone engine defaults from `[rclone]` (the build flag still gates it). */
    val rcloneEnabled: Boolean = false,
    val rclonePath: String = "",
    val rcloneRoot: Boolean = false,
    val rcloneArgs: List<String> = emptyList(),
    /** Post-copy verification: "files" (this run) or "folder" (whole tree). */
    val rcloneVerify: String = "files",
    /** Whether the root-service engine may run (build-gated; falls back to smbj). */
    val rootServiceEnabled: Boolean = false,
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
    /** Snapshots to keep per source family (services/whatsapp/contacts/sms/callLogs). */
    val retention: Map<String, Int> = emptyMap(),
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
            .put("schedules", JSONArray(schedules.map { it.toJson() }))
            .put("wifiOnly", wifiOnly)
            .put("chargingOnly", chargingOnly)
            .put("homeSsid", homeSsid ?: "")
            .put("batteryFloorPercent", batteryFloorPercent)
            .put("maxRunMinutes", maxRunMinutes)
            .put("batchLimit", batchLimit)
            .put("galleryAutoSync", galleryAutoSync)
            .put("sourcePreset", sourcePreset)
            .put("enabledSourceIds", JSONArray(enabledSourceIds.toList()))
            .put("gallerySourceIds", JSONArray(gallerySourceIds.toList()))
            .put("mode", mode)
            .put("rcloneEnabled", rcloneEnabled)
            .put("rclonePath", rclonePath)
            .put("rcloneRoot", rcloneRoot)
            .put("rcloneArgs", JSONArray(rcloneArgs))
            .put("rcloneVerify", rcloneVerify)
            .put("rootServiceEnabled", rootServiceEnabled)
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
            .put("retention", JSONObject(retention))
            .put("savedAtMs", savedAtMs)
        val folders = JSONArray()
        customFolders.forEach { folders.put(it.toJson()) }
        root.put("customFolders", folders)
        return root
    }

    companion object {
        const val SCHEMA_VERSION = 1

        /** Maps the MethodChannel payload plus already-parsed custom folders. */
        fun fromMap(map: Map<*, *>, customFolders: List<CustomFolderSpec>): ScheduleConfig =
            ScheduleConfig(
                enabled = map["enabled"] as? Boolean ?: false,
                schedules = (map["schedules"] as? List<*>)
                    ?.mapNotNull { (it as? Map<*, *>)?.let(ScheduleEntry::fromMap) }
                    ?.takeIf { it.isNotEmpty() }
                    ?: listOf(ScheduleEntry(id = "default")),
                wifiOnly = map["wifiOnly"] as? Boolean ?: true,
                chargingOnly = map["chargingOnly"] as? Boolean ?: false,
                homeSsid = (map["homeSsid"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                batteryFloorPercent = ((map["batteryFloorPercent"] as? Number)?.toInt() ?: 20)
                    .coerceIn(0, 100),
                maxRunMinutes = ((map["maxRunMinutes"] as? Number)?.toInt() ?: 30)
                    .coerceAtLeast(0),
                batchLimit = ((map["batchLimit"] as? Number)?.toInt() ?: 200)
                    .coerceAtLeast(0),
                galleryAutoSync = map["galleryAutoSync"] as? Boolean ?: false,
                sourcePreset = (map["sourcePreset"] as? String)?.trim().orEmpty()
                    .ifEmpty { "current" },
                enabledSourceIds = (map["enabledSourceIds"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.toSet()
                    ?: emptySet(),
                gallerySourceIds = (map["gallerySourceIds"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.toSet()
                    ?: emptySet(),
                mode = (map["mode"] as? String)?.takeIf { it == "crop" } ?: "copy",
                rcloneEnabled = map["rcloneEnabled"] as? Boolean ?: false,
                rclonePath = (map["rclonePath"] as? String)?.trim().orEmpty(),
                rcloneRoot = map["rcloneRoot"] as? Boolean ?: false,
                rcloneArgs = (map["rcloneArgs"] as? List<*>)?.mapNotNull { it as? String }
                    ?.filter { it.isNotBlank() }
                    ?: emptyList(),
                rcloneVerify = (map["rcloneVerify"] as? String)
                    ?.takeIf { it in RCLONE_VERIFY_VALUES } ?: "files",
                rootServiceEnabled = map["rootServiceEnabled"] as? Boolean ?: false,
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
                retention = (map["retention"] as? Map<*, *>)?.entries
                    ?.mapNotNull { entry ->
                        (entry.value as? Number)?.toInt()?.let { entry.key.toString() to it }
                    }
                    ?.toMap()
                    ?: emptyMap(),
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
                schedules = root.optJSONArray("schedules")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i ->
                        arr.optJSONObject(i)?.let(ScheduleEntry::fromJson)
                    }
                }?.takeIf { it.isNotEmpty() } ?: listOf(ScheduleEntry(id = "default")),
                wifiOnly = root.optBoolean("wifiOnly", true),
                chargingOnly = root.optBoolean("chargingOnly", false),
                homeSsid = root.optString("homeSsid").takeIf { it.isNotBlank() },
                batteryFloorPercent = root.optInt("batteryFloorPercent", 20),
                maxRunMinutes = root.optInt("maxRunMinutes", 30),
                batchLimit = root.optInt("batchLimit", 200),
                galleryAutoSync = root.optBoolean("galleryAutoSync", false),
                sourcePreset = root.optString("sourcePreset", "current"),
                enabledSourceIds = ids,
                gallerySourceIds = root.optJSONArray("gallerySourceIds")?.toStringList()?.toSet()
                    ?: emptySet(),
                mode = root.optString("mode", "copy"),
                rcloneEnabled = root.optBoolean("rcloneEnabled", false),
                rclonePath = root.optString("rclonePath"),
                rcloneRoot = root.optBoolean("rcloneRoot", false),
                rcloneArgs = root.optJSONArray("rcloneArgs")?.toStringList() ?: emptyList(),
                rcloneVerify = root.optString("rcloneVerify", "files")
                    .takeIf { it in RCLONE_VERIFY_VALUES } ?: "files",
                rootServiceEnabled = root.optBoolean("rootServiceEnabled", false),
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
                retention = root.optJSONObject("retention")?.let { obj ->
                    obj.keys().asSequence().associateWith { obj.optInt(it, 0) }
                } ?: emptyMap(),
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
        "snapshot" to obj.optBoolean("snapshot", true),
        "fileSource" to obj.optBoolean("fileSource", false),
        "formatter" to obj.optString("formatter"),
        "template" to obj.optString("template"),
        "retention" to if (obj.has("retention")) obj.optInt("retention") else null,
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
    .put("snapshot", snapshot)
    .put("fileSource", fileSource)
    .put("formatter", formatter)
    .put("template", template)
    .apply { retention?.let { put("retention", it) } }

/** Accepted rclone read-back scopes: this run's files, the whole tree, or none. */
internal val RCLONE_VERIFY_VALUES = setOf("files", "folder", "none")

/** Engines a schedule window may select. */
internal val TRANSFER_ENGINES = setOf("smb", "rclone", "rootservice")
