package uback.rodvieirasilva.github.io.schedule

import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.discovery.CustomFolderSpec
import uback.rodvieirasilva.github.io.transfer.S3BackupClient
import uback.rodvieirasilva.github.io.transfer.SmbConnectionConfig

/** One recurring backup window (weekdays 1=Mon..7=Sun at a local hour:minute). */
data class ScheduleEntry(
    val id: String,
    val days: Set<Int> = (1..7).toSet(),
    val hour: Int = 3,
    val minute: Int = 0,
    val enabled: Boolean = true,
    /** Saved selection bound to this window ("" = the current source selection). */
    val selectionId: String = "",
    /** Resolved source ids for this window (empty = the config's current selection). */
    val sourceIds: Set<String> = emptySet(),
    /** Only back up files modified in the last N days (0 = everything). */
    val recentDays: Int = 0,
    /** Per-window overrides (null = inherit [ScheduleConfig]); 0 = unlimited. */
    val batchLimit: Int? = null,
    val maxRunMinutes: Int? = null,
    /** Per-window mode override: "copy" or "crop" (null = inherit). */
    val mode: String? = null,
    /** Per-window transfer engine: "smb", "rclone" or "rootservice" (null = inherit). */
    val engine: String? = null,
    /** Per-window override for running rclone through su (null = inherit). */
    val rcloneRoot: Boolean? = null,
    /** Per-window verification scope: "files" or "folder" (null = inherit). */
    val rcloneVerify: String? = null,
    /** Extra rclone flags appended after the generated ones. */
    val rcloneArgs: List<String>? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("days", JSONArray(days.sorted()))
        .put("hour", hour)
        .put("minute", minute)
        .put("enabled", enabled)
        .put("sourceSelection", selectionId)
        .put("sourceIds", JSONArray(sourceIds.sorted()))
        .put("recentDays", recentDays)
        .apply {
            batchLimit?.let { put("batchLimit", it) }
            maxRunMinutes?.let { put("maxRunMinutes", it) }
            mode?.let { put("mode", it) }
            engine?.let { put("engine", it) }
            rcloneRoot?.let { put("rcloneRoot", it) }
            rcloneVerify?.let { put("rcloneVerify", it) }
            rcloneArgs?.let { put("rcloneArgs", JSONArray(it)) }
        }

    companion object {
        fun fromJson(obj: JSONObject): ScheduleEntry = ScheduleEntry(
            id = obj.optString("id"),
            days = obj.optJSONArray("days")?.let { arr ->
                (0 until arr.length())
                    .map { arr.optInt(it, -1) }
                    .filter { it in 1..7 }
                    .toSet()
            } ?: (1..7).toSet(),
            hour = obj.optInt("hour", 3).coerceIn(0, 23),
            minute = obj.optInt("minute", 0).coerceIn(0, 59),
            enabled = obj.optBoolean("enabled", true),
            selectionId = obj.optString("sourceSelection"),
            sourceIds = obj.optJSONArray("sourceIds")?.toStringList()?.toSet() ?: emptySet(),
            recentDays = obj.optInt("recentDays", 0).coerceAtLeast(0),
            batchLimit = if (obj.has("batchLimit")) obj.optInt("batchLimit").coerceAtLeast(0) else null,
            maxRunMinutes = if (obj.has("maxRunMinutes")) {
                obj.optInt("maxRunMinutes").coerceAtLeast(0)
            } else {
                null
            },
            mode = obj.optString("mode").takeIf { it == "copy" || it == "crop" },
            engine = obj.optString("engine").takeIf { it in TRANSFER_ENGINES },
            rcloneRoot = if (obj.has("rcloneRoot")) obj.optBoolean("rcloneRoot") else null,
            rcloneVerify = obj.optString("rcloneVerify").takeIf { it in RCLONE_VERIFY_VALUES },
            rcloneArgs = obj.optJSONArray("rcloneArgs")?.toStringList(),
        )

        fun fromMap(map: Map<*, *>): ScheduleEntry = ScheduleEntry(
            id = (map["id"] as? String).orEmpty(),
            days = (map["days"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.toSet()
                ?: (1..7).toSet(),
            hour = ((map["hour"] as? Number)?.toInt() ?: 3).coerceIn(0, 23),
            minute = ((map["minute"] as? Number)?.toInt() ?: 0).coerceIn(0, 59),
            enabled = map["enabled"] as? Boolean ?: true,
            selectionId = (map["sourceSelection"] as? String).orEmpty(),
            sourceIds = (map["sourceIds"] as? List<*>)
                ?.mapNotNull { it as? String }
                ?.toSet()
                ?: emptySet(),
            recentDays = ((map["recentDays"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            batchLimit = (map["batchLimit"] as? Number)?.toInt()?.coerceAtLeast(0),
            maxRunMinutes = (map["maxRunMinutes"] as? Number)?.toInt()?.coerceAtLeast(0),
            mode = (map["mode"] as? String)?.takeIf { it == "copy" || it == "crop" },
            engine = (map["engine"] as? String)?.takeIf { it in TRANSFER_ENGINES },
            rcloneRoot = map["rcloneRoot"] as? Boolean,
            rcloneVerify = (map["rcloneVerify"] as? String)
                ?.takeIf { it in RCLONE_VERIFY_VALUES },
            rcloneArgs = (map["rcloneArgs"] as? List<*>)?.mapNotNull { it as? String },
        )
    }
}
