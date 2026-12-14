package uback.rodvieirasilva.github.io.discovery

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import java.io.File
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.Timestamps
import uback.rodvieirasilva.github.io.chat.telegram.TelegramDeltaExporter
import uback.rodvieirasilva.github.io.chat.whatsapp.WhatsAppDeltaExporter
import uback.rodvieirasilva.github.io.root.RootStaging

data class DiscoveredMediaItem(
    val id: String,
    val contentUri: String?,
    val fileName: String,
    val localPath: String,
    val sourceId: String,
    val sourceFolder: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val mimeType: String,
    val isSnapshot: Boolean = false,
    val isReadOnly: Boolean = false,
    val deltaScope: String? = null,
    val deltaMaxRowId: Long = 0L,
    /** Explicit remote directory (relative to the device folder); null = media YYYY/MM layout. */
    val remoteDirRel: String? = null,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "id" to id,
        "contentUri" to contentUri,
        "fileName" to fileName,
        "localPath" to localPath,
        "sourceId" to sourceId,
        "sourceFolder" to sourceFolder,
        "sizeBytes" to sizeBytes,
        "createdAtMs" to createdAtMs,
        "mimeType" to mimeType,
        "isSnapshot" to isSnapshot,
        "isReadOnly" to isReadOnly,
        "deltaScope" to deltaScope,
        "deltaMaxRowId" to deltaMaxRowId,
        "remoteDirRel" to remoteDirRel,
    )
}
