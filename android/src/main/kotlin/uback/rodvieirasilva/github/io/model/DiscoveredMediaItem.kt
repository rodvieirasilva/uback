package uback.rodvieirasilva.github.io.model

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
