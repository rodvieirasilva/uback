package uback.rodvieirasilva.github.io

/**
 * Single source of truth for the built-in backup sources.
 *
 * Every leaf is declared once with its remote sub-path, classifier rule, delete
 * policy and exporter strategy. Sets and rule tables that used to be maintained
 * separately in [MediaSourceClassifier] are derived from this list, so adding a
 * source is a one-entry data change.
 *
 * See docs/SOURCES.md for the target model (providers, types, settings).
 */
object SourceCatalog {

    /** What may happen to the local file after a verified transfer. */
    enum class DeletePolicy {
        /** Delete only after the remote SHA-256 read-back passed (the gate). */
        VERIFIED,

        /** Never delete: chat databases and other read-only sources. */
        NEVER,

        /** Generated or staged copies: delete once the run is verified. */
        TEMP,
    }

    /** How a source produces its files. */
    enum class Exporter {
        FILES,
        SNAPSHOT,
        WHATSAPP_DELTA,
        TELEGRAM_DELTA,
    }

    /** Ordered folder-prefix rule: most specific first. */
    data class Rule(
        val prefixes: List<String>,
        val mediaKinds: Set<String>,
        val sourceId: String,
        val remoteSubpath: String,
    )

    data class SourceSpec(
        val id: String,
        val remoteSubpath: String,
        val prefixes: List<String> = emptyList(),
        val mediaKinds: Set<String> = emptySet(),
        val deletePolicy: DeletePolicy = DeletePolicy.VERIFIED,
        val exporter: Exporter = Exporter.FILES,
        val enabledByDefault: Boolean = false,
    )

    /**
     * A chat app family. [pathMarkers] decide which app a file belongs to;
     * the first matching app wins (Business before WhatsApp, as its path
     * contains "whatsapp" too).
     */
    data class ChatApp(
        val idPrefix: String,
        val remotePrefix: String,
        val pathMarkers: List<String>,
    )

    /** Folder marker -> leaf suffix, optionally requiring a media kind. */
    data class ChatMediaRule(
        val markers: List<String>,
        val requiredKind: String?,
        val idSuffix: String,
    )

    val chatApps: List<ChatApp> = listOf(
        ChatApp("whatsapp_business", "whatsapp-business", listOf("whatsapp business", "com.whatsapp.w4b")),
        ChatApp("whatsapp", "whatsapp", listOf("whatsapp")),
    )

    val chatMediaRules: List<ChatMediaRule> = listOf(
        ChatMediaRule(listOf("voice notes"), "audio", "audios"),
        ChatMediaRule(listOf("images"), "image", "images"),
        ChatMediaRule(listOf("video"), "video", "videos"),
        ChatMediaRule(listOf("audio"), "audio", "audios"),
        ChatMediaRule(listOf("documents"), null, "documents"),
    )

    /** Telegram: folder marker or media kind maps to a leaf suffix, in priority order. */
    data class TelegramRule(
        val markers: List<String>,
        val mediaKind: String,
        val idSuffix: String,
    )

    val telegramRules: List<TelegramRule> = listOf(
        TelegramRule(listOf("telegram documents"), "document", "documents"),
        TelegramRule(listOf("telegram audio"), "audio", "audios"),
        TelegramRule(listOf("telegram video"), "video", "videos"),
        TelegramRule(listOf("telegram images"), "image", "images"),
    )

    /** Files that match no Telegram rule are treated as documents. */
    const val TELEGRAM_FALLBACK_SUFFIX: String = "documents"

    private fun files(
        id: String,
        remote: String,
        prefixes: List<String> = emptyList(),
        kinds: Set<String> = emptySet(),
        deletePolicy: DeletePolicy = DeletePolicy.VERIFIED,
        enabled: Boolean = false,
    ) = SourceSpec(id, remote, prefixes, kinds, deletePolicy, Exporter.FILES, enabled)

    private fun whatsappFamily(app: String, slug: String): List<SourceSpec> = listOf(
        files("$app.received.images", "$slug/received/images", enabled = app == "whatsapp"),
        files("$app.received.videos", "$slug/received/videos", enabled = app == "whatsapp"),
        files("$app.received.audios", "$slug/received/audios", enabled = app == "whatsapp"),
        files("$app.received.documents", "$slug/received/documents", enabled = app == "whatsapp"),
        files("$app.sent.images", "$slug/sent/images", enabled = app == "whatsapp"),
        files("$app.sent.videos", "$slug/sent/videos", enabled = app == "whatsapp"),
        files("$app.sent.audios", "$slug/sent/audios", enabled = app == "whatsapp"),
        files("$app.sent.documents", "$slug/sent/documents", enabled = app == "whatsapp"),
        files("$app.databases", "$slug/databases", deletePolicy = DeletePolicy.NEVER, enabled = app == "whatsapp"),
        SourceSpec(
            id = "$app.deltas",
            remoteSubpath = "$slug/deltas",
            deletePolicy = DeletePolicy.TEMP,
            exporter = Exporter.WHATSAPP_DELTA,
            enabledByDefault = app == "whatsapp",
        ),
    )

    val sources: List<SourceSpec> = listOf(
        // Camera & gallery (Expert RAW first: most specific prefix wins)
        files("camera.raw", "camera/raw", listOf("dcim/expert raw"), setOf("image"), enabled = true),
        files("camera.images", "camera", listOf("dcim/camera"), setOf("image"), enabled = true),
        files("camera.videos", "camera", listOf("dcim/camera"), setOf("video"), enabled = true),
        files(
            "screenshots",
            "screenshots",
            listOf("dcim/screenshots", "pictures/screenshots"),
            setOf("image", "video"),
            enabled = true,
        ),
        files(
            "screen_recordings",
            "screen-recordings",
            listOf("dcim/screen recordings", "movies/screenrecords"),
            setOf("video", "image"),
            enabled = true,
        ),
        // Chat apps
        *whatsappFamily("whatsapp", "whatsapp").toTypedArray(),
        *whatsappFamily("whatsapp_business", "whatsapp-business").toTypedArray(),
        files("telegram.images", "telegram/images"),
        files("telegram.videos", "telegram/videos"),
        files("telegram.audios", "telegram/audios"),
        files("telegram.documents", "telegram/documents"),
        SourceSpec(
            id = "telegram.deltas",
            remoteSubpath = "telegram/deltas",
            deletePolicy = DeletePolicy.TEMP,
            exporter = Exporter.TELEGRAM_DELTA,
        ),
        // Photo editors & social
        files("editors.lightroom", "editors/lightroom", listOf("pictures/lightroom"), enabled = true),
        files("editors.snapseed", "editors/snapseed", listOf("pictures/snapseed"), enabled = true),
        files(
            "editors.instagram",
            "editors/instagram",
            listOf("pictures/instagram", "movies/instagram"),
        ),
        files(
            "editors.other",
            "editors/other",
            listOf("dcim/restored", "pictures/canva", "dcim/100pint"),
        ),
        // Audio, documents, downloads
        files(
            "recordings",
            "recordings",
            listOf(
                "recordings", "voice recorder", "soundrecorder", "callrecordings",
                "music/recordings", "miui/sound_recorder", "audiorecorder", "call",
            ),
            setOf("audio"),
            enabled = true,
        ),
        files("documents", "documents", listOf("documents"), enabled = true),
        files("downloads.media", "downloads/media", listOf("download", "downloads"), setOf("image", "video")),
        files("downloads.documents", "downloads/documents", listOf("download", "downloads"), setOf("document")),
        files("downloads.other", "downloads/other", listOf("download", "downloads")),
        // Device snapshots (generated exports)
        SourceSpec(
            id = "snapshots.contacts",
            remoteSubpath = "snapshots/contacts",
            deletePolicy = DeletePolicy.TEMP,
            exporter = Exporter.SNAPSHOT,
        ),
        SourceSpec(
            id = "snapshots.sms",
            remoteSubpath = "snapshots/sms",
            deletePolicy = DeletePolicy.TEMP,
            exporter = Exporter.SNAPSHOT,
        ),
        SourceSpec(
            id = "snapshots.call_logs",
            remoteSubpath = "snapshots/call-logs",
            deletePolicy = DeletePolicy.TEMP,
            exporter = Exporter.SNAPSHOT,
        ),
    )

    /**
     * Device-relative folders walked directly (they may hold `.nomedia` files
     * that MediaStore never indexes). Root-backed and custom folders are added
     * by [MediaSourceClassifier.directScanRoots].
     */
    val scanRootPaths: List<String> = listOf(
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

    private val specsById: Map<String, SourceSpec> = sources.associateBy { it.id }

    val fileIds: Set<String> = idsWhere { it.exporter == Exporter.FILES }
    val snapshotIds: Set<String> = idsWhere { it.exporter == Exporter.SNAPSHOT }
    val deltaIds: Set<String> = idsWhere {
        it.exporter == Exporter.WHATSAPP_DELTA || it.exporter == Exporter.TELEGRAM_DELTA
    }
    val readOnlyIds: Set<String> = idsWhere { it.deletePolicy == DeletePolicy.NEVER }
    val enabledByDefaultIds: Set<String> = idsWhere { it.enabledByDefault }

    /** Folder rules, most specific first (declaration order is preserved). */
    val rules: List<Rule> = sources
        .filter { it.prefixes.isNotEmpty() }
        .map { Rule(it.prefixes, it.mediaKinds, it.id, it.remoteSubpath) }

    fun byId(id: String): SourceSpec? = specsById[id]

    fun deletePolicy(id: String): DeletePolicy =
        specsById[id]?.deletePolicy ?: DeletePolicy.VERIFIED

    private fun idsWhere(predicate: (SourceSpec) -> Boolean): Set<String> =
        sources.filter(predicate).map { it.id }.toSet()
}
