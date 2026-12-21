package uback.rodvieirasilva.github.io.model

import uback.rodvieirasilva.github.io.transfer.RcloneRun
import uback.rodvieirasilva.github.io.transfer.S3BackupClient
import uback.rodvieirasilva.github.io.transfer.SmbConnectionConfig

data class BackupItemPayload(
    val id: String,
    val contentUri: String?,
    val fileName: String,
    val localPath: String,
    val sourceFolder: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val isSnapshot: Boolean = false,
    val isReadOnly: Boolean = false,
    val deltaScope: String? = null,
    val deltaMaxRowId: Long = 0L,
    val remoteDirRel: String? = null,
)

data class BackupJobRequest(
    val smbConfig: SmbConnectionConfig,
    val mode: String, // "copy" or "crop"
    val deviceFolder: String,
    val items: List<BackupItemPayload>,
    val destinationType: String = "smb_nas",
    val s3Config: S3BackupClient.S3Config? = null,
    val smbParallelEnabled: Boolean = false,
    val smbParallelWorkers: Int = 3,
    /** `manual`, `scheduled` or `gallery_sync` (recorded in the remote execution history). */
    val trigger: String = "manual",
    /** Soft per-run deadline enforced between items (0 = unlimited). */
    val maxRunMinutes: Int = 0,
    /** Snapshots to keep per source family on the destination (empty = no pruning). */
    val retention: Map<String, Int> = emptyMap(),
    /** Per-source keep overrides keyed by remote subpath (source options). */
    val retentionOverrides: Map<String, Int> = emptyMap(),
    /**
     * When true, files are uploaded and verified but nothing local is finalised
     * (no delta watermark commit, no snapshot temp cleanup, no crop deletion):
     * a later destination still needs the same files.
     */
    val holdLocalState: Boolean = false,
    /** Destination shown in the progress card and notification, e.g. "NAS (2/3)". */
    val destinationLabel: String = "",
    /** False for intermediate destinations of a multi-destination run. */
    val notifyCompletion: Boolean = true,
    /** True when a scheduler worker claimed the running slot for this request. */
    val claimedSlot: Boolean = false,
    /** rclone engine settings when the window opts in (null = smbj). */
    val rclone: RcloneRun? = null,
    /** Run the transfer inside the libsu root process (engine = "rootservice"). */
    val useRootService: Boolean = false,
)
