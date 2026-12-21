package uback.rodvieirasilva.github.io.discovery

import uback.rodvieirasilva.github.io.transfer.RemoteFormatter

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

/** Direct filesystem scan (including root-only folders). Used by [MediaDiscovery]. */
internal object DirectScan {
    private val yearFormat = java.text.SimpleDateFormat("yyyy", java.util.Locale.US)
    private val monthFormat = java.text.SimpleDateFormat("MM", java.util.Locale.US)
    private val dayFormat = java.text.SimpleDateFormat("dd", java.util.Locale.US)


    fun scanDirectRoots(
        enabledSources: Set<String>,
        customFolders: List<CustomFolderSpec>,
        seenPaths: HashSet<String>,
        out: MutableList<DiscoveredMediaItem>,
        stagedRoots: List<String> = emptyList(),
        runStamp: String = "",
    ) {
        for (root in MediaSourceClassifier.directScanRoots(customFolders)) {
            val includeHidden = customFolders
                .firstOrNull { rootMatches(it, root) }
                ?.includeHidden == true
            walkFiles(root, includeHidden) { file ->
                val kind = MediaSourceClassifier.fileKindFromPath(file.name, null)
                val classified = MediaSourceClassifier.classify(null, file.absolutePath, kind, customFolders) ?: return@walkFiles
                if (!customFolderAccepts(customFolders, classified.sourceId, file.name, kind)) return@walkFiles
                if (!enabledSources.contains(classified.sourceId)) return@walkFiles
                val size = file.length()
                if (size <= 0L) return@walkFiles
                val key = canonicalKey(file.absolutePath)
                if (!seenPaths.add(key)) return@walkFiles

                val createdAtMs = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                val stagedRoot = stagedRoots.firstOrNull {
                    file.absolutePath.startsWith("$it${File.separator}")
                }
                val spec = customFolders.firstOrNull { it.id == classified.sourceId }
                val remoteDirRel = when {
                    stagedRoot != null -> {
                        val parent = file.parentFile?.absolutePath.orEmpty()
                        val relativeDir = when {
                            parent == stagedRoot -> ""
                            parent.startsWith("$stagedRoot${File.separator}") ->
                                parent.removePrefix("$stagedRoot${File.separator}")
                                    .replace(File.separatorChar, '/')
                            else -> ""
                        }
                        RootStaging.sourceDir(
                            remoteSubpath = classified.remoteSubpath,
                            stamp = runStamp,
                            relativeDir = relativeDir,
                            snapshot = spec?.snapshot != false,
                        )
                    }
                    // Explicit layout from the source config (template/mirror/...).
                    spec != null && spec.formatter.isNotEmpty() ->
                        RemoteFormatter.resolve(
                            formatter = spec.formatter,
                            template = spec.template,
                            destination = classified.remoteSubpath,
                            relativeDir = relativeDirOf(root, file),
                            stamp = runStamp,
                            tokens = mapOf(
                                "source_id" to classified.sourceId,
                                "name" to file.name,
                                "ext" to file.extension,
                                "yyyy" to yearFormat.format(java.util.Date(createdAtMs)),
                                "MM" to monthFormat.format(java.util.Date(createdAtMs)),
                                "dd" to dayFormat.format(java.util.Date(createdAtMs)),
                            ),
                        )
                    // Chat databases & backups are snapshots too (no media YYYY/MM layout).
                    classified.sourceId.endsWith(".databases") ||
                        classified.sourceId.endsWith(".backups") ->
                        RootStaging.snapshotDir(classified.remoteSubpath, runStamp)
                    else -> null
                }
                out.add(
                    DiscoveredMediaItem(
                        id = "fs_${key.hashCode()}",
                        contentUri = null,
                        fileName = file.name,
                        localPath = file.absolutePath,
                        sourceId = classified.sourceId,
                        sourceFolder = classified.remoteSubpath,
                        sizeBytes = size,
                        createdAtMs = createdAtMs,
                        mimeType = MediaSourceClassifier.mimeTypeFor(file.name, kind),
                        isReadOnly = SourceCatalog.deletePolicy(classified.sourceId) ==
                            SourceCatalog.DeletePolicy.NEVER,
                        // Staged root copies are temp files: delete after verified upload.
                        isSnapshot = stagedRoot != null,
                        remoteDirRel = remoteDirRel,
                    ),
                )
            }
        }
    }

    /** Path of [file] relative to the walked [root] (empty at the root itself). */
    private fun relativeDirOf(root: File, file: File): String {
        val parent = file.parentFile?.absolutePath.orEmpty()
        val rootPath = root.absolutePath
        return when {
            parent == rootPath -> ""
            parent.startsWith("$rootPath${File.separator}") ->
                parent.removePrefix("$rootPath${File.separator}").replace(File.separatorChar, '/')
            else -> ""
        }
    }

    fun rootMatches(spec: CustomFolderSpec, root: File): Boolean {
        val specRoot = File(spec.relativePath).let {
            if (it.isAbsolute) it else File(android.os.Environment.getExternalStorageDirectory(), spec.relativePath)
        }
        return runCatching { specRoot.canonicalPath == root.canonicalPath }.getOrDefault(false)
    }

    fun customFolderAccepts(
        customFolders: List<CustomFolderSpec>,
        sourceId: String,
        fileName: String?,
        fileKind: String,
    ): Boolean {
        val spec = customFolders.firstOrNull { it.id == sourceId } ?: return true
        if (!spec.acceptsKind(fileKind)) return false
        if (fileName.isNullOrBlank()) return true
        return spec.accepts(fileName)
    }

    data class RootFile(val path: String, val sizeBytes: Long, val mtimeMs: Long)

    /**
     * Walks a root-only folder through su without staging a copy (rclone-root runs):
     * the engine later reads the same original paths as root.
     */
    fun scanRootFolder(
        folder: CustomFolderSpec,
        enabledSources: Set<String>,
        seenPaths: HashSet<String>,
        out: MutableList<DiscoveredMediaItem>,
        runStamp: String,
    ) {
        if (!enabledSources.contains(folder.id)) return
        val searchPath = if (folder.fileSource) {
            val only = folder.includePatterns.singleOrNull() ?: return
            "${folder.relativePath.trimEnd('/')}/$only"
        } else {
            folder.relativePath
        }
        val rootPrefix = folder.relativePath.trimEnd('/')
        for (file in listRootFiles(searchPath) ?: return) {
            val name = file.path.substringAfterLast('/')
            if (!folder.includeHidden && file.path.split('/').any { it.startsWith(".") }) continue
            if (!folder.accepts(name)) continue
            val kind = MediaSourceClassifier.fileKindFromPath(name, null)
            if (!folder.acceptsKind(kind)) continue
            if (file.sizeBytes <= 0L) continue
            if (!seenPaths.add(canonicalKey(file.path))) continue
            val relativeDir = file.path
                .removePrefix("$rootPrefix/")
                .substringBeforeLast('/', "")
            val remoteDirRel = RootStaging.sourceDir(
                remoteSubpath = folder.remoteSubpath,
                stamp = runStamp,
                relativeDir = relativeDir,
                snapshot = folder.snapshot,
            )
            out.add(
                DiscoveredMediaItem(
                    id = "fs_${canonicalKey(file.path).hashCode()}",
                    contentUri = null,
                    fileName = name,
                    localPath = file.path,
                    sourceId = folder.id,
                    sourceFolder = folder.remoteSubpath,
                    sizeBytes = file.sizeBytes,
                    createdAtMs = file.mtimeMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    mimeType = MediaSourceClassifier.mimeTypeFor(name, kind),
                    isReadOnly = SourceCatalog.deletePolicy(folder.id) ==
                        SourceCatalog.DeletePolicy.NEVER,
                    // Original root files are never temp copies: nothing to delete afterwards.
                    isSnapshot = false,
                    remoteDirRel = remoteDirRel,
                ),
            )
        }
    }

    /** Lists files under [path] as root: `size mtime name` (the name may contain spaces). */
    fun listRootFiles(path: String): List<RootFile>? = runCatching {
        val process = ProcessBuilder(
            "su",
            "-c",
            "find ${RootStaging.shellQuote(path)} -type f -print0 | " +
                "xargs -0 stat -c '%s %Y %n'",
        ).start()
        val lines = process.inputStream.bufferedReader().readLines()
        if (process.waitFor() != 0) return null
        lines.mapNotNull { line ->
            val parts = line.split(" ", limit = 3)
            if (parts.size < 3) {
                null
            } else {
                RootFile(
                    path = parts[2],
                    sizeBytes = parts[0].toLongOrNull() ?: 0L,
                    mtimeMs = (parts[1].toLongOrNull() ?: 0L) * 1000L,
                )
            }
        }
    }.getOrNull()

    fun walkFiles(dir: File, includeHidden: Boolean = false, onFile: (File) -> Unit) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (!includeHidden && child.name.startsWith(".")) continue
            if (child.isDirectory) {
                walkFiles(child, includeHidden, onFile)
            } else if (child.isFile) {
                onFile(child)
            }
        }
    }

    fun canonicalKey(path: String): String =
        runCatching { File(path).canonicalPath }.getOrDefault(path)
}
