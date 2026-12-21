package uback.rodvieirasilva.github.io.transfer

import android.content.Context
import java.io.File
import uback.rodvieirasilva.github.io.model.BackupItemPayload
import uback.rodvieirasilva.github.io.chat.telegram.TelegramDeltaExporter
import uback.rodvieirasilva.github.io.chat.whatsapp.WhatsAppDeltaState

/**
 * The one post-verification duty list, shared by every transfer engine:
 * commit delta watermarks -> push the updated remote state -> drop snapshot
 * temp files -> delete the local original (Crop mode only, never read-only).
 *
 * Every caller runs this strictly after the upload's SHA-256 read-back passed,
 * so the strict deletion gate lives in one place.
 */
object VerifiedItemFinalizer {

    data class Result(
        /** A WhatsApp/Telegram watermark advanced; the remote state should be pushed. */
        val stateCommitted: Boolean = false,
        /** A local deletion was attempted (Crop mode on a deletable item). */
        val deletionAttempted: Boolean = false,
        /** Whether the attempted deletion actually removed the file. */
        val deletionSucceeded: Boolean = true,
    )

    /**
     * @param holdLocalState true while another destination still needs the same
     *   files: nothing local is finalised.
     * @param onStateCommitted invoked after a watermark advanced, so the caller
     *   can push the state to its destination (SMB, S3, ...).
     * @param onBeforeDelete invoked right before the Crop-mode deletion, for
     *   progress reporting.
     * @param deleteLocal overrides the deletion itself (e.g. `su rm` for
     *   root-owned paths); defaults to [MediaCleaner].
     */
    fun finalize(
        context: Context,
        item: BackupItemPayload,
        mode: String,
        holdLocalState: Boolean = false,
        onStateCommitted: (() -> Unit)? = null,
        onBeforeDelete: (() -> Unit)? = null,
        deleteLocal: (BackupItemPayload) -> Boolean = { payload ->
            MediaCleaner.deleteVerifiedFile(context, payload.localPath, payload.contentUri)
        },
    ): Result {
        if (holdLocalState) return Result()

        var stateCommitted = false
        if (!item.deltaScope.isNullOrBlank() && item.deltaMaxRowId > 0L) {
            WhatsAppDeltaState.commitFromDeltaFile(
                context = context,
                scope = item.deltaScope,
                deltaFile = File(item.localPath),
                fallbackMaxRowId = item.deltaMaxRowId,
            )
            stateCommitted = true
        }
        if (item.id.startsWith("telegram_delta_")) {
            TelegramDeltaExporter.commitWatermark(context, item.id)
            stateCommitted = true
        }
        if (stateCommitted) onStateCommitted?.invoke()

        // Snapshot & delta temp files live in app cache: always removed after a
        // verified upload, never the real Contacts/SMS/Call Logs export.
        if (item.isSnapshot) {
            runCatching { File(item.localPath).delete() }
            return Result(stateCommitted = stateCommitted)
        }

        // Strict Deletion Gate (Crop Mode): only after full verification, and
        // never for read-only sources (e.g. WhatsApp Databases & Backups).
        if (mode == "crop" && !item.isReadOnly) {
            onBeforeDelete?.invoke()
            return Result(
                stateCommitted = stateCommitted,
                deletionAttempted = true,
                deletionSucceeded = deleteLocal(item),
            )
        }
        return Result(stateCommitted = stateCommitted)
    }
}
