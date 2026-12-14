package uback.rodvieirasilva.github.io

import android.os.Environment
import java.io.File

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
            )
        }
    }
}

/**
 * Classifies MediaStore and filesystem paths into leaf MediaSource IDs and remote subpaths.
 */
object MediaSourceClassifier {

    val BUILTIN_FILE_SOURCE_IDS: Set<String> = setOf(
        "camera.images",
        "camera.videos",
        "camera.raw",
        "screenshots",
        "screen_recordings",
        "whatsapp.received.images",
        "whatsapp.received.videos",
        "whatsapp.received.audios",
        "whatsapp.received.documents",
        "whatsapp.sent.images",
        "whatsapp.sent.videos",
        "whatsapp.sent.audios",
        "whatsapp.sent.documents",
        "whatsapp.databases",
        "whatsapp_business.received.images",
        "whatsapp_business.received.videos",
        "whatsapp_business.received.audios",
        "whatsapp_business.received.documents",
        "whatsapp_business.sent.images",
        "whatsapp_business.sent.videos",
        "whatsapp_business.sent.audios",
        "whatsapp_business.sent.documents",
        "whatsapp_business.databases",
        "telegram.images",
        "telegram.videos",
        "telegram.audios",
        "telegram.documents",
        "editors.lightroom",
        "editors.snapseed",
        "editors.instagram",
        "editors.other",
        "recordings",
        "documents",
        "downloads.media",
        "downloads.documents",
        "downloads.other",
    )

    val SNAPSHOT_SOURCE_IDS: Set<String> = setOf(
        "snapshots.contacts",
        "snapshots.sms",
        "snapshots.call_logs",
    )

    val DELTA_SOURCE_IDS: Set<String> = setOf(
        "whatsapp.deltas",
        "whatsapp_business.deltas",
        "telegram.deltas",
    )

    /**
     * Sources that live on device storage and MUST NEVER be deleted even in Crop Mode
     * (e.g., WhatsApp encrypted chat databases & local backups).
     */
    val READ_ONLY_SOURCE_IDS: Set<String> = setOf(
        "whatsapp.databases",
        "whatsapp_business.databases",
    )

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
     * Ordered mapping of device folder prefixes to leaf source IDs.
     * Rules are evaluated top to bottom (most specific first), so adding a source or
     * changing a folder is a one-line data change instead of a new branch.
     */
    private data class SourceRule(
        val prefixes: List<String>,
        val kinds: Set<String>,
        val sourceId: String,
        val remoteSubpath: String,
    )

    private val DEFAULT_RULES: List<SourceRule> = listOf(
        // Camera (Expert RAW is more specific than DCIM/Camera)
        SourceRule(listOf("dcim/expert raw"), setOf("image"), "camera.raw", "camera/raw"),
        SourceRule(listOf("dcim/camera"), setOf("image"), "camera.images", "camera"),
        SourceRule(listOf("dcim/camera"), setOf("video"), "camera.videos", "camera"),
        // Screenshots & screen recordings
        SourceRule(
            listOf("dcim/screenshots", "pictures/screenshots"),
            setOf("image", "video"),
            "screenshots",
            "screenshots",
        ),
        SourceRule(
            listOf("dcim/screen recordings", "movies/screenrecords"),
            setOf("video", "image"),
            "screen_recordings",
            "screen-recordings",
        ),
        // Photo editors & social
        SourceRule(listOf("pictures/lightroom"), emptySet(), "editors.lightroom", "editors/lightroom"),
        SourceRule(listOf("pictures/snapseed"), emptySet(), "editors.snapseed", "editors/snapseed"),
        SourceRule(
            listOf("pictures/instagram", "movies/instagram"),
            emptySet(),
            "editors.instagram",
            "editors/instagram",
        ),
        SourceRule(
            listOf("dcim/restored", "pictures/canva", "dcim/100pint"),
            emptySet(),
            "editors.other",
            "editors/other",
        ),
        // Recorded audios (voice recorder apps)
        SourceRule(
            listOf(
                "recordings", "voice recorder", "soundrecorder", "callrecordings",
                "music/recordings", "miui/sound_recorder", "audiorecorder", "call",
            ),
            setOf("audio"),
            "recordings",
            "recordings",
        ),
        // Documents
        SourceRule(listOf("documents"), emptySet(), "documents", "documents"),
        // Downloads (split by media kind; the last rule catches everything else)
        SourceRule(
            listOf("download", "downloads"),
            setOf("image", "video"),
            "downloads.media",
            "downloads/media",
        ),
        SourceRule(
            listOf("download", "downloads"),
            setOf("document"),
            "downloads.documents",
            "downloads/documents",
        ),
        SourceRule(listOf("download", "downloads"), emptySet(), "downloads.other", "downloads/other"),
    )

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
        if (norm.contains("whatsapp business") || norm.contains("com.whatsapp.w4b")) {
            return classifyWhatsAppFamily(norm, fileKind, "whatsapp_business", "whatsapp-business")
        }
        if (norm.contains("whatsapp")) {
            return classifyWhatsAppFamily(norm, fileKind, "whatsapp", "whatsapp")
        }
        if (norm.contains("telegram")) {
            return classifyTelegram(norm, fileKind)
        }

        // 2. Generic folder rules
        for (rule in DEFAULT_RULES) {
            if (rule.kinds.isNotEmpty() && fileKind !in rule.kinds) continue
            if (rule.prefixes.any { matchesPrefix(norm, it) }) {
                return ClassifiedSource(rule.sourceId, rule.remoteSubpath)
            }
        }

        return null
    }

    private fun classifyWhatsAppFamily(
        norm: String,
        fileKind: String,
        idPrefix: String,
        remotePrefix: String,
    ): ClassifiedSource? {
        if (norm.contains("/databases") || norm.endsWith("/databases") || norm == "databases") {
            return ClassifiedSource("$idPrefix.databases", "$remotePrefix/databases")
        }
        if (norm.contains("/backups") || norm.endsWith("/backups") || norm == "backups") {
            return ClassifiedSource("$idPrefix.databases", "$remotePrefix/backups")
        }

        val isSent = norm.contains("/sent/") || norm.endsWith("/sent")
        val dir = if (isSent) "sent" else "received"

        if (norm.contains("voice notes")) {
            if (fileKind != "audio") return null
            return ClassifiedSource("$idPrefix.$dir.audios", "$remotePrefix/$dir/audios")
        }
        if (norm.contains("images")) {
            if (fileKind != "image") return null
            return ClassifiedSource("$idPrefix.$dir.images", "$remotePrefix/$dir/images")
        }
        if (norm.contains("video")) {
            if (fileKind != "video") return null
            return ClassifiedSource("$idPrefix.$dir.videos", "$remotePrefix/$dir/videos")
        }
        if (norm.contains("audio")) {
            if (fileKind != "audio") return null
            return ClassifiedSource("$idPrefix.$dir.audios", "$remotePrefix/$dir/audios")
        }
        if (norm.contains("documents")) {
            return ClassifiedSource("$idPrefix.$dir.documents", "$remotePrefix/$dir/documents")
        }
        return null
    }

    private fun classifyTelegram(norm: String, fileKind: String): ClassifiedSource? {
        return when {
            norm.contains("telegram documents") || fileKind == "document" ->
                ClassifiedSource("telegram.documents", "telegram/documents")
            norm.contains("telegram audio") || fileKind == "audio" ->
                ClassifiedSource("telegram.audios", "telegram/audios")
            norm.contains("telegram video") || fileKind == "video" ->
                ClassifiedSource("telegram.videos", "telegram/videos")
            norm.contains("telegram images") || fileKind == "image" ->
                ClassifiedSource("telegram.images", "telegram/images")
            else -> ClassifiedSource("telegram.documents", "telegram/documents")
        }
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
        val builtInPaths = listOf(
            "DCIM/Expert RAW",
            "DCIM/Screen recordings",
            "Movies/Screenrecords",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents",
            "Android/media/com.whatsapp/WhatsApp/Databases",
            "Android/media/com.whatsapp/WhatsApp/Backups",
            "WhatsApp/Media/WhatsApp Images",
            "WhatsApp/Media/WhatsApp Video",
            "WhatsApp/Media/WhatsApp Audio",
            "WhatsApp/Media/WhatsApp Voice Notes",
            "WhatsApp/Media/WhatsApp Documents",
            "WhatsApp/Databases",
            "WhatsApp/Backups",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Video",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Audio",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Databases",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Backups",
            "Android/media/org.telegram.messenger/Telegram",
            "Pictures/Telegram",
            "Movies/Telegram",
            "Download/Telegram",
            "Pictures/WhatsApp Images",
            "Movies/WhatsApp Video",
            "Music/WhatsApp Audio",
            "Pictures/Lightroom",
            "Pictures/Snapseed",
            "Pictures/Instagram",
            "Movies/Instagram",
            "DCIM/Restored",
            "Pictures/Canva",
            "DCIM/100PINT",
            "Recordings",
            "Voice Recorder",
            "SoundRecorder",
            "CallRecordings",
            "Music/Recordings",
            "Documents",
            "Download",
        )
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
