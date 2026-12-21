package uback.rodvieirasilva.github.io.backup

import uback.rodvieirasilva.github.io.UbackLog
import uback.rodvieirasilva.github.io.model.CustomFolderSpec
import uback.rodvieirasilva.github.io.settings.RetentionSettings
import uback.rodvieirasilva.github.io.transfer.SmbTransferClient
import uback.rodvieirasilva.github.io.model.BackupJobRequest

/**
 * Snapshot retention: maps a remote parent folder (one per source) to its keep
 * count and prunes it.
 *
 * The default is by source type; a source may override it with its own entry
 * keyed by its remote subpath (custom folders do, from their options).
 */
internal object SnapshotRetention {

    fun keep(
        parent: String,
        retention: Map<String, Int>,
        overrides: Map<String, Int> = emptyMap(),
    ): Int {
        val override = overrides.entries
            .filter { parent == it.key || parent.startsWith("${it.key}/") }
            .maxByOrNull { it.key.length }
        if (override != null) return override.value.coerceAtLeast(0)

        val family = when {
            parent.startsWith("services") -> RetentionSettings.SERVICES
            parent.startsWith("whatsapp") -> RetentionSettings.WHATSAPP
            parent.startsWith("snapshots/contacts") -> RetentionSettings.CONTACTS
            parent.startsWith("snapshots/sms") -> RetentionSettings.SMS
            parent.startsWith("snapshots/call") -> RetentionSettings.CALL_LOGS
            else -> RetentionSettings.OTHER
        }
        return retention[family]
            ?: retention[RetentionSettings.OTHER]
            ?: RetentionSettings.defaults.getValue(family)
    }

    /** Per-source overrides keyed by each folder's remote subpath. */
    fun overrides(folders: List<CustomFolderSpec>): Map<String, Int> =
        folders.mapNotNull { spec ->
            spec.retention?.let { spec.remoteSubpath.trim('/') to it }
        }.toMap()

    /** Deletes snapshot folders beyond the configured keep count (SMB only). */
    fun prune(
        smbClient: SmbTransferClient,
        request: BackupJobRequest,
        parents: Set<String>,
    ) {
        if (parents.isEmpty() || request.retention.isEmpty()) return
        for (parent in parents) {
            val keep = keep(parent, request.retention, request.retentionOverrides)
            if (keep <= 0) continue
            val remoteDir = listOf(request.smbConfig.basePath, request.deviceFolder, parent)
                .filter { it.isNotBlank() }
                .joinToString("/")
            runCatching { smbClient.pruneSnapshots(remoteDir, keep) }
                .onSuccess { removed ->
                    if (removed > 0) {
                        UbackLog.i("UBack", "Retention removed $removed snapshot(s) from $parent (keep $keep)")
                    }
                }
                .onFailure {
                    UbackLog.w("UBack", "Retention prune failed for $parent: ${it.message}")
                }
        }
    }
}
