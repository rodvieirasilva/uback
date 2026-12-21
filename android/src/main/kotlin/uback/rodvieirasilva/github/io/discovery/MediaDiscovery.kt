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
import uback.rodvieirasilva.github.io.model.DiscoveredMediaItem
import uback.rodvieirasilva.github.io.model.CustomFolderSpec

object MediaDiscovery {

    fun getDeviceName(context: Context): String {
        val globalName = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()
        if (!globalName.isNullOrBlank()) return globalName.trim()

        val secureName = runCatching {
            Settings.Secure.getString(context.contentResolver, "bluetooth_name")
        }.getOrNull()
        if (!secureName.isNullOrBlank()) return secureName.trim()

        return Build.MODEL ?: "android"
    }

    /**
     * Discovers items across [enabledSources] and [customFolders]. When [perSourceLimit] is
     * provided, caps each source to its oldest [perSourceLimit] candidates first, then merges
     * and sorts globally oldest-first across ALL enabled sources.
     */
    fun discover(
        context: Context,
        enabledSources: Set<String> = MediaSourceClassifier.ALL_BUILTIN_SOURCE_IDS,
        customFolders: List<CustomFolderSpec> = emptyList(),
        perSourceLimit: Int? = null,
        whatsappKey: String? = null,
        rootStaging: Boolean = true,
    ): List<DiscoveredMediaItem> {
        if (enabledSources.isEmpty()) return emptyList()

        // Root-only folders (services under /data/adb) are copied into the app cache first,
        // unless the run reads them as root (rclone-root): then they are listed via su.
        val staging = RootStaging.stage(context, customFolders, enabled = rootStaging)
        val scanFolders = staging.folders
        val seenPaths = HashSet<String>()
        val collected = mutableListOf<DiscoveredMediaItem>()
        val runStamp = Timestamps.compact()

        for (folder in scanFolders.filter { it.rootBacked }) {
            DirectScan.scanRootFolder(folder, enabledSources, seenPaths, collected, runStamp)
        }

        queryCollection(
            context = context,
            collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            mediaKind = "image",
            enabledSources = enabledSources,
            customFolders = scanFolders,
            seenPaths = seenPaths,
            out = collected,
        )
        queryCollection(
            context = context,
            collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            mediaKind = "video",
            enabledSources = enabledSources,
            customFolders = scanFolders,
            seenPaths = seenPaths,
            out = collected,
        )
        queryCollection(
            context = context,
            collectionUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            mediaKind = "audio",
            enabledSources = enabledSources,
            customFolders = scanFolders,
            seenPaths = seenPaths,
            out = collected,
        )

        // Direct filesystem scan for .nomedia directories, Documents, Downloads, RAW, Telegram, Custom folders.
        // Root-backed folders that stayed unstaged were walked through su above.
        DirectScan.scanDirectRoots(
            enabledSources = enabledSources,
            customFolders = scanFolders.filterNot { it.rootBacked },
            seenPaths = seenPaths,
            out = collected,
            stagedRoots = staging.stagedRoots,
            runStamp = runStamp,
        )

        // Read-only device snapshot exports (Contacts / SMS / Call Logs) if enabled.
        collected.addAll(SnapshotExporter.exportEnabledSnapshots(context, enabledSources))

        // Incremental WhatsApp .crypt15 SQLite delta exports (only new messages since last verified watermark).
        collected.addAll(WhatsAppDeltaExporter.exportEnabledDeltas(context, enabledSources, whatsappKey))

        // Incremental Telegram TDLib SQLite delta exports (only new messages since last verified watermark).
        collected.addAll(TelegramDeltaExporter.exportEnabledDeltas(context, enabledSources))

        val comparator = compareBy<DiscoveredMediaItem> { it.createdAtMs }
            .thenBy { it.fileName }
            .thenBy { it.id }

        if (perSourceLimit != null && perSourceLimit > 0) {
            val capped = collected
                .groupBy { it.sourceId }
                .values
                .flatMap { list -> list.sortedWith(comparator).take(perSourceLimit) }
            return capped.sortedWith(comparator)
        }

        collected.sortWith(comparator)
        return collected
    }

    /**
     * Fast aggregate stats (count + totalBytes) per leaf source ID across MediaStore,
     * direct directories (including user custom folders), device snapshots, and WhatsApp deltas.
     */
    fun getSourceStats(
        context: Context,
        customFolders: List<CustomFolderSpec> = emptyList(),
        whatsappKey: String? = null,
    ): Map<String, Map<String, Any>> {
        val allIds = MediaSourceClassifier.BUILTIN_FILE_SOURCE_IDS + customFolders.map { it.id }
        val counts = mutableMapOf<String, Int>()
        val bytes = mutableMapOf<String, Long>()
        for (id in allIds) {
            counts[id] = 0
            bytes[id] = 0L
        }

        val seenPaths = HashSet<String>()
        accumulateMediaStoreStats(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image", customFolders, seenPaths, counts, bytes)
        accumulateMediaStoreStats(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video", customFolders, seenPaths, counts, bytes)
        accumulateMediaStoreStats(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "audio", customFolders, seenPaths, counts, bytes)
        accumulateDirectStats(customFolders, seenPaths, counts, bytes)

        val result = allIds.associateWith { id ->
            mapOf<String, Any>(
                "count" to (counts[id] ?: 0),
                "totalBytes" to (bytes[id] ?: 0L),
            )
        }.toMutableMap()

        result.putAll(SnapshotExporter.estimateStats(context))
        result.putAll(WhatsAppDeltaExporter.estimateStats(context, whatsappKey))
        result.putAll(TelegramDeltaExporter.estimateStats(context))
        for (folder in customFolders.filter { it.rootBacked }) {
            result[folder.id] = mapOf(
                "count" to 0,
                "totalBytes" to 0L,
                "statusNote" to "Root folder · staged at backup",
            )
        }
        if (!hasMediaAccess(context)) {
            // Without media access every MediaStore-backed source is unreadable:
            // say so instead of showing a misleading 0 files / 0 B.
            for ((id, current) in result.entries.toList()) {
                if (current["statusNote"] == null) {
                    result[id] = current + mapOf("permissionRequired" to true)
                }
            }
        }
        return result
    }

    private fun hasMediaAccess(context: Context): Boolean {
        val mediaGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
        val allFiles = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            android.os.Environment.isExternalStorageManager()
        return mediaGranted || allFiles
    }

    private fun accumulateMediaStoreStats(
        context: Context,
        collectionUri: Uri,
        mediaKind: String,
        customFolders: List<CustomFolderSpec>,
        seenPaths: HashSet<String>,
        counts: MutableMap<String, Int>,
        bytes: MutableMap<String, Long>,
    ) {
        val projection = mutableListOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.SIZE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
        }

        context.contentResolver.query(
            collectionUri,
            projection.toTypedArray(),
            buildActiveSelection(),
            null,
            null,
        )?.use { cursor ->
            val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val localPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                val relPath = if (relIdx >= 0) cursor.getString(relIdx) else null
                val classified = MediaSourceClassifier.classify(relPath, localPath, mediaKind, customFolders) ?: continue
                if (!DirectScan.customFolderAccepts(customFolders, classified.sourceId, localPath?.substringAfterLast('/'), mediaKind)) continue
                val size = cursor.getLong(sizeIdx)
                if (size <= 0L) continue
                if (!localPath.isNullOrBlank()) {
                    val key = DirectScan.canonicalKey(localPath)
                    if (!seenPaths.add(key)) continue
                }
                counts[classified.sourceId] = (counts[classified.sourceId] ?: 0) + 1
                bytes[classified.sourceId] = (bytes[classified.sourceId] ?: 0L) + size
            }
        }
    }

    private fun accumulateDirectStats(
        customFolders: List<CustomFolderSpec>,
        seenPaths: HashSet<String>,
        counts: MutableMap<String, Int>,
        bytes: MutableMap<String, Long>,
    ) {
        for (root in MediaSourceClassifier.directScanRoots(customFolders)) {
            DirectScan.walkFiles(root) { file ->
                val kind = MediaSourceClassifier.fileKindFromPath(file.name, null)
                val classified = MediaSourceClassifier.classify(null, file.absolutePath, kind, customFolders) ?: return@walkFiles
                if (!DirectScan.customFolderAccepts(customFolders, classified.sourceId, file.name, kind)) return@walkFiles
                val size = file.length()
                if (size <= 0L) return@walkFiles
                val key = DirectScan.canonicalKey(file.absolutePath)
                if (!seenPaths.add(key)) return@walkFiles
                counts[classified.sourceId] = (counts[classified.sourceId] ?: 0) + 1
                bytes[classified.sourceId] = (bytes[classified.sourceId] ?: 0L) + size
            }
        }
    }

    private fun buildActiveSelection(): String {
        val selectionParts = mutableListOf("${MediaStore.MediaColumns.SIZE} > 0")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selectionParts.add("${MediaStore.MediaColumns.IS_PENDING} = 0")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            selectionParts.add("${MediaStore.MediaColumns.IS_TRASHED} = 0")
        }
        return selectionParts.joinToString(" AND ")
    }

    private fun queryCollection(
        context: Context,
        collectionUri: Uri,
        mediaKind: String,
        enabledSources: Set<String>,
        customFolders: List<CustomFolderSpec>,
        seenPaths: HashSet<String>,
        out: MutableList<DiscoveredMediaItem>,
    ) {
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
            projection.add(MediaStore.MediaColumns.DATE_TAKEN)
            projection.add(MediaStore.MediaColumns.IS_PENDING)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projection.add(MediaStore.MediaColumns.IS_TRASHED)
        }

        context.contentResolver.query(
            collectionUri,
            projection.toTypedArray(),
            buildActiveSelection(),
            null,
            null,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val modIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else {
                -1
            }
            val takenIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val idLong = cursor.getLong(idIdx)
                val localPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                val relPath = if (relIdx >= 0) cursor.getString(relIdx) else null

                val classified = MediaSourceClassifier.classify(relPath, localPath, mediaKind, customFolders) ?: continue
                if (!DirectScan.customFolderAccepts(customFolders, classified.sourceId, localPath?.substringAfterLast('/'), mediaKind)) continue
                if (!enabledSources.contains(classified.sourceId)) continue
                if (localPath.isNullOrBlank()) continue

                val file = File(localPath)
                if (!file.exists() || !file.isFile) continue
                val key = DirectScan.canonicalKey(file.absolutePath)
                if (!seenPaths.add(key)) continue

                val fileName = cursor.getString(nameIdx) ?: file.name
                val sizeBytes = cursor.getLong(sizeIdx).takeIf { it > 0L } ?: file.length()
                if (sizeBytes <= 0L) continue

                val dateTaken = if (takenIdx >= 0 && !cursor.isNull(takenIdx)) {
                    cursor.getLong(takenIdx)
                } else {
                    0L
                }
                val dateModMs = cursor.getLong(modIdx) * 1000L
                val fileModMs = file.lastModified()
                val createdAtMs = when {
                    dateTaken > 0L -> dateTaken
                    dateModMs > 0L -> dateModMs
                    fileModMs > 0L -> fileModMs
                    else -> System.currentTimeMillis()
                }

                val mime = (if (mimeIdx >= 0) cursor.getString(mimeIdx) else null)
                    ?: MediaSourceClassifier.mimeTypeFor(fileName, mediaKind)

                val contentUri = ContentUris.withAppendedId(collectionUri, idLong).toString()
                val uniqueId = "${mediaKind}_$idLong"

                out.add(
                    DiscoveredMediaItem(
                        id = uniqueId,
                        contentUri = contentUri,
                        fileName = fileName,
                        localPath = file.absolutePath,
                        sourceId = classified.sourceId,
                        sourceFolder = classified.remoteSubpath,
                        sizeBytes = sizeBytes,
                        createdAtMs = createdAtMs,
                        mimeType = mime,
                        isReadOnly = SourceCatalog.deletePolicy(classified.sourceId) ==
                            SourceCatalog.DeletePolicy.NEVER,
                    ),
                )
            }
        }
    }
}
