package uback.rodvieirasilva.github.io.schedule

import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.model.CustomFolderSpec

/** JSON codec for the sealed `uback.schedule.v1` payload. */
fun ScheduleConfig.toJson(): JSONObject {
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

fun ScheduleConfig.Companion.fromJson(raw: String): ScheduleConfig? {
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    val ids = root.optJSONArray("enabledSourceIds")?.toStringList()?.toSet() ?: emptySet()
    val folders = root.optJSONArray("customFolders")?.let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let(::customFolderFromJson)
        }
    } ?: emptyList()
    return ScheduleConfig(
        schemaVersion = root.optInt("schemaVersion", ScheduleConfig.SCHEMA_VERSION),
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
