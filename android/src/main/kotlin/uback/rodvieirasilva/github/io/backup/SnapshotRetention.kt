package uback.rodvieirasilva.github.io.backup

import uback.rodvieirasilva.github.io.UbackLog
import uback.rodvieirasilva.github.io.transfer.SmbTransferClient

/** Snapshot retention: maps a remote parent folder to its keep count and prunes. */
internal object SnapshotRetention {

    fun keep(parent: String, retention: Map<String, Int>): Int? = when {
        parent.startsWith("services") -> retention["services"]
        parent.startsWith("whatsapp") -> retention["whatsapp"]
        parent.startsWith("snapshots/contacts") -> retention["contacts"]
        parent.startsWith("snapshots/sms") -> retention["sms"]
        parent.startsWith("snapshots/call") -> retention["callLogs"]
        else -> null
    }

    /** Deletes snapshot folders beyond the configured keep count (SMB only). */
    fun prune(
        smbClient: SmbTransferClient,
        request: BackupJobRequest,
        parents: Set<String>,
    ) {
        if (parents.isEmpty() || request.retention.isEmpty()) return
        for (parent in parents) {
            val keep = keep(parent, request.retention) ?: continue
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
