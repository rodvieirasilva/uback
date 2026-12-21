package uback.rodvieirasilva.github.io.schedule

import uback.rodvieirasilva.github.io.model.CustomFolderSpec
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
    }
}

/** Accepted rclone read-back scopes: this run's files, the whole tree, or none. */
internal val RCLONE_VERIFY_VALUES = setOf("files", "folder", "none")

/** Engines a schedule window may select. */
internal val TRANSFER_ENGINES = setOf("smb", "rclone", "rootservice")
