package uback.rodvieirasilva.github.io.discovery

import android.os.Environment
import java.io.File
import uback.rodvieirasilva.github.io.SourceCatalog

data class ClassifiedSource(
    val sourceId: String,
    val remoteSubpath: String,
)

data class CustomFolderSpec(
    val id: String,
    val relativePath: String,
    val remoteSubpath: String,
    val includePatterns: List<String> = emptyList(),
    val mediaKinds: Set<String> = emptySet(),
    /** Root-only path (e.g. `/data/adb/<service>`), staged through `su` before discovery. */
    val rootBacked: Boolean = false,
    /** Include dot-files/dot-folders (e.g. `.env`, `.ssh`) while walking this folder. */
    val includeHidden: Boolean = false,
    /**
     * Root-backed sources go to a timestamped snapshot folder per run by
     * default; `false` mirrors the source tree at a stable path, so a re-run
     * only uploads new files (the transfer client skips verified ones).
     */
    val snapshot: Boolean = true,
    /** Single-file exporter: [relativePath] is its parent and only the file is staged. */
    val fileSource: Boolean = false,
    /**
     * Destination layout: `date` (default media YYYY/MM), `mirror`, `snapshot`,
     * `flat` or `template`. See [uback.rodvieirasilva.github.io.transfer.RemoteFormatter].
     */
    val formatter: String = "",
    /** Used when [formatter] is `template`, e.g. `{destination}/{name}`. */
    val template: String = "",
    /** Snapshot keep override for this source (null = the type default). */
    val retention: Int? = null,
) {
    val normalizedRelativePath: String = relativePath
        .replace('\\', '/')
        .replace(Regex("^/storage/emulated/\\d+/"), "")
        .replace(Regex("^/sdcard/"), "")
        .trim('/')
        .lowercase()

    /** Optional media kind filter (`image`, `video`, `audio`, `document`, `other`). */
    fun acceptsKind(fileKind: String): Boolean = mediaKinds.isEmpty() || mediaKinds.contains(fileKind)

    /** Whether [fileName] passes this folder's optional include filter (globs like `*.mp4`). */
    fun accepts(fileName: String): Boolean {
        if (includePatterns.isEmpty()) return true
        return includePatterns.any { pattern ->
            val regex = globToRegex(pattern)
            regex != null && regex.matches(fileName)
        }
    }

    companion object {
        private val regexCache = java.util.concurrent.ConcurrentHashMap<String, Regex?>()

        private fun globToRegex(pattern: String): Regex? {
            val trimmed = pattern.trim()
            if (trimmed.isEmpty()) return null
            return regexCache.getOrPut(trimmed) {
                val sb = StringBuilder("^")
                for (ch in trimmed) {
                    when (ch) {
                        '*' -> sb.append(".*")
                        '?' -> sb.append('.')
                        else -> sb.append(Regex.escape(ch.toString()))
                    }
                }
                sb.append('$')
                runCatching { Regex(sb.toString(), RegexOption.IGNORE_CASE) }.getOrNull()
            }
        }

        fun fromMap(map: Map<*, *>): CustomFolderSpec? {
            val id = (map["id"] as? String)?.trim().orEmpty()
            val rel = (map["relativePath"] as? String)?.trim().orEmpty()
            if (id.isEmpty() || rel.isEmpty()) return null
            val slug = (map["slug"] as? String)?.trim().takeIf { !it.isNullOrEmpty() }
                ?: id.removePrefix("custom.").ifBlank { "folder" }
            val configuredSubpath = (map["remoteSubpath"] as? String)?.trim().orEmpty()
            val remoteSubpath = if (configuredSubpath.isNotEmpty()) {
                configuredSubpath
                    .replace('\\', '/')
                    .split('/')
                    .filter { it.isNotEmpty() && it != "." && it != ".." }
                    .joinToString("/")
            } else {
                "custom/$slug"
            }
            val patterns = (map["includePatterns"] as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.takeIf { p -> p.isNotEmpty() } }
                ?: emptyList()
            val kinds = (map["mediaKinds"] as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.lowercase()?.takeIf { k -> k.isNotEmpty() } }
                ?.toSet()
                ?: emptySet()
            return CustomFolderSpec(
                id = id,
                relativePath = rel,
                remoteSubpath = remoteSubpath.ifEmpty { "custom/$slug" },
                includePatterns = patterns,
                mediaKinds = kinds,
                rootBacked = map["rootBacked"] == true,
                includeHidden = map["includeHidden"] == true,
                snapshot = map["snapshot"] != false,
                fileSource = map["fileSource"] == true,
                formatter = (map["formatter"] as? String)?.trim()?.lowercase().orEmpty(),
                template = (map["template"] as? String)?.trim().orEmpty(),
                retention = (map["retention"] as? Number)?.toInt()?.coerceAtLeast(0),
            )
        }
    }
}

/**
 * Classifies MediaStore and filesystem paths into leaf MediaSource IDs and remote subpaths.
 */
object MediaSourceClassifier {

    // Derived from SourceCatalog. Kept as aliases so existing callers keep working.

    val BUILTIN_FILE_SOURCE_IDS: Set<String> = SourceCatalog.fileIds
    val SNAPSHOT_SOURCE_IDS: Set<String> = SourceCatalog.snapshotIds
    val DELTA_SOURCE_IDS: Set<String> = SourceCatalog.deltaIds

    /**
     * Sources that live on device storage and MUST NEVER be deleted even in Crop Mode
     * (e.g., WhatsApp encrypted chat databases & local backups).
     */
    val READ_ONLY_SOURCE_IDS: Set<String> = SourceCatalog.readOnlyIds

    val ALL_BUILTIN_SOURCE_IDS: Set<String> =
        BUILTIN_FILE_SOURCE_IDS + SNAPSHOT_SOURCE_IDS + DELTA_SOURCE_IDS

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "dng", "bmp", "tif", "tiff")
    private val VIDEO_EXTS = setOf("mp4", "mkv", "mov", "3gp", "webm", "avi", "m4v")
    private val AUDIO_EXTS = setOf("opus", "m4a", "mp3", "aac", "ogg", "wav", "amr", "3ga", "flac", "awb")
    private val DOC_EXTS = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv",
        "rtf", "odt", "ods", "odp", "epub", "json", "xml", "vcf",
    )

    fun fileKindFromPath(fileName: String, mimeType: String?): String {
        val m = (mimeType ?: "").lowercase()
        if (m.startsWith("image/")) return "image"
        if (m.startsWith("video/")) return "video"
        if (m.startsWith("audio/")) return "audio"

        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            ext in IMAGE_EXTS -> "image"
            ext in VIDEO_EXTS -> "video"
            ext in AUDIO_EXTS -> "audio"
            ext in DOC_EXTS -> "document"
            else -> "other"
        }
    }

    /**
     * Classifies a path against the generic folder rules. Chat apps keep their
     * own strategies below because one folder holds both received and sent media.
     */
    fun classify(
        relativePath: String?,
        absolutePath: String?,
        fileKind: String,
        customFolders: List<CustomFolderSpec> = emptyList(),
    ): ClassifiedSource? {
        val norm = normalizeDir(relativePath, absolutePath)
        if (norm.isEmpty()) return null

        // 0. Custom folders / config rules (matched first so configured paths always win)
        for (custom in customFolders) {
            val prefix = custom.normalizedRelativePath
            if (prefix.isNotEmpty() && matchesPrefix(norm, prefix)) {
                return ClassifiedSource(custom.id, custom.remoteSubpath)
            }
        }

        // 1. App-specific chat families (WhatsApp / Telegram have their own internal layouts)
        val chatApp = SourceCatalog.chatApps.firstOrNull { app ->
            app.pathMarkers.any { norm.contains(it) }
        }
        if (chatApp != null) {
            return classifyWhatsAppFamily(norm, fileKind, chatApp)
        }
        if (norm.contains("telegram")) {
            return classifyTelegram(norm, fileKind)
        }

        // 2. Generic folder rules
        for (rule in SourceCatalog.rules) {
            if (rule.mediaKinds.isNotEmpty() && fileKind !in rule.mediaKinds) continue
            if (rule.prefixes.any { matchesPrefix(norm, it) }) {
                return ClassifiedSource(rule.sourceId, rule.remoteSubpath)
            }
        }

        return null
    }

    private fun classifyWhatsAppFamily(
        norm: String,
        fileKind: String,
        app: SourceCatalog.ChatApp,
    ): ClassifiedSource? {
        if (norm.contains("/databases") || norm.endsWith("/databases") || norm == "databases") {
            return ClassifiedSource("${app.idPrefix}.databases", "${app.remotePrefix}/databases")
        }
        if (norm.contains("/backups") || norm.endsWith("/backups") || norm == "backups") {
            return ClassifiedSource("${app.idPrefix}.databases", "${app.remotePrefix}/backups")
        }

        val isSent = norm.contains("/sent/") || norm.endsWith("/sent")
        val dir = if (isSent) "sent" else "received"

        for (rule in SourceCatalog.chatMediaRules) {
            if (rule.markers.none { norm.contains(it) }) continue
            if (rule.requiredKind != null && fileKind != rule.requiredKind) return null
            return ClassifiedSource(
                "${app.idPrefix}.$dir.${rule.idSuffix}",
                "${app.remotePrefix}/$dir/${rule.idSuffix}",
            )
        }
        return null
    }

    private fun classifyTelegram(norm: String, fileKind: String): ClassifiedSource {
        for (rule in SourceCatalog.telegramRules) {
            if (rule.markers.any { norm.contains(it) } || fileKind == rule.mediaKind) {
                return ClassifiedSource(
                    "telegram.${rule.idSuffix}",
                    "telegram/${rule.idSuffix}",
                )
            }
        }
        val fallback = SourceCatalog.TELEGRAM_FALLBACK_SUFFIX
        return ClassifiedSource("telegram.$fallback", "telegram/$fallback")
    }

    private fun normalizeDir(relativePath: String?, absolutePath: String?): String {
        val raw = (absolutePath?.takeIf { it.isNotBlank() } ?: relativePath ?: "")
            .replace('\\', '/')
            .lowercase()

        val stripped = raw
            .replace(Regex("^/storage/emulated/\\d+/"), "")
            .replace(Regex("^/sdcard/"), "")
            .trim('/')

        val lastSlash = stripped.lastIndexOf('/')
        return if (!absolutePath.isNullOrBlank() && lastSlash > 0) {
            stripped.substring(0, lastSlash)
        } else {
            stripped
        }
    }

    private fun matchesPrefix(dir: String, prefix: String): Boolean =
        dir == prefix || dir.startsWith("$prefix/")

    /**
     * Direct filesystem roots covering `.nomedia` folders (WhatsApp Sent/Voice Notes/Documents,
     * Telegram, etc.), Documents, Downloads, Screen Recordings, RAW, Editors, and Custom Folders.
     */
    fun directScanRoots(customFolders: List<CustomFolderSpec> = emptyList()): List<File> {
        val root = Environment.getExternalStorageDirectory()
        val builtInPaths = SourceCatalog.scanRootPaths
        val allPaths = builtInPaths + customFolders.map { it.relativePath.trimEnd('/') }
        return allPaths
            .map { path ->
                val file = File(path)
                if (file.isAbsolute) file else File(root, path.trimStart('/'))
            }
            .filter { it.exists() && it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
    }

    fun mimeTypeFor(fileName: String, fileKind: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic", "heif" -> "image/heic"
            "dng" -> "image/x-adobe-dng"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "opus" -> "audio/opus"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "amr" -> "audio/amr"
            "pdf" -> "application/pdf"
            "txt", "md", "csv" -> "text/plain"
            "json" -> "application/json"
            "vcf" -> "text/vcard"
            else -> if (fileKind in setOf("image", "video", "audio")) "$fileKind/*" else "application/octet-stream"
        }
    }
}
