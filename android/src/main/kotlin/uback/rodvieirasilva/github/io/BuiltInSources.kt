package uback.rodvieirasilva.github.io

import uback.rodvieirasilva.github.io.SourceCatalog.DeletePolicy
import uback.rodvieirasilva.github.io.SourceCatalog.Exporter
import uback.rodvieirasilva.github.io.SourceCatalog.SourceGroup
import uback.rodvieirasilva.github.io.SourceCatalog.SourceSpec

/**
 * The built-in source entries, as data: each one owns its display name,
 * classifier prefixes, media kinds and device folders. [SourceCatalog] derives
 * the id sets, rules and scan roots from this list.
 */
internal object BuiltInSources {

    private fun files(
        id: String,
        remote: String,
        name: String,
        prefixes: List<String> = emptyList(),
        kinds: Set<String> = emptySet(),
        roots: List<String> = emptyList(),
        deletePolicy: DeletePolicy = DeletePolicy.VERIFIED,
        enabled: Boolean = false,
    ) = SourceSpec(
        id = id,
        remoteSubpath = remote,
        displayName = name,
        prefixes = prefixes,
        mediaKinds = kinds,
        deletePolicy = deletePolicy,
        exporter = Exporter.FILES,
        enabledByDefault = enabled,
        scanRoots = roots,
    )

    private fun generated(
        id: String,
        remote: String,
        name: String,
        exporter: Exporter,
        deletePolicy: DeletePolicy,
        enabled: Boolean = false,
    ) = SourceSpec(
        id = id,
        remoteSubpath = remote,
        displayName = name,
        deletePolicy = deletePolicy,
        exporter = exporter,
        enabledByDefault = enabled,
    )

    /**
     * One chat app family: media folders per direction/kind plus databases and
     * deltas. [packageDir] is the app's external media directory; [media] is the
     * folder-name prefix (`WhatsApp`, `WhatsApp Business`).
     */
    private fun whatsappFamily(
        app: String,
        slug: String,
        packageDir: String,
        media: String,
        legacy: Boolean,
    ): List<SourceSpec> {
        val enabled = app == "whatsapp"
        val mediaDir = "$packageDir/Media"
        val legacyMedia = if (legacy) "WhatsApp/Media" else ""
        fun mediaRoot(name: String) = "$mediaDir/$media $name"
        fun legacyRoot(name: String) = if (legacy) listOf("$legacyMedia/$name") else emptyList()

        return listOf(
            files(
                "$app.received.images",
                "$slug/received/images",
                "Images",
                roots = listOf(mediaRoot("Images")) + legacyRoot("WhatsApp Images") +
                    if (legacy) listOf("Pictures/WhatsApp Images") else emptyList(),
                enabled = enabled,
            ),
            files(
                "$app.received.videos",
                "$slug/received/videos",
                "Videos",
                roots = listOf(mediaRoot("Video")) + legacyRoot("WhatsApp Video") +
                    if (legacy) listOf("Movies/WhatsApp Video") else emptyList(),
                enabled = enabled,
            ),
            files(
                "$app.received.audios",
                "$slug/received/audios",
                "Audios & Voice Notes",
                roots = listOf(mediaRoot("Audio"), mediaRoot("Voice Notes")) +
                    legacyRoot("WhatsApp Audio") + legacyRoot("WhatsApp Voice Notes") +
                    if (legacy) listOf("Music/WhatsApp Audio") else emptyList(),
                enabled = enabled,
            ),
            files(
                "$app.received.documents",
                "$slug/received/documents",
                "Documents",
                roots = listOf(mediaRoot("Documents")) + legacyRoot("WhatsApp Documents"),
                enabled = enabled,
            ),
            files("$app.sent.images", "$slug/sent/images", "Images", enabled = enabled),
            files("$app.sent.videos", "$slug/sent/videos", "Videos", enabled = enabled),
            files("$app.sent.audios", "$slug/sent/audios", "Audios", enabled = enabled),
            files("$app.sent.documents", "$slug/sent/documents", "Documents", enabled = enabled),
            files(
                "$app.databases",
                "$slug/databases",
                "Chat Databases",
                // Legacy DB/backup folders are not under Media/.
                roots = listOf("$packageDir/Databases", "$packageDir/Backups") +
                    if (legacy) listOf("WhatsApp/Databases", "WhatsApp/Backups") else emptyList(),
                deletePolicy = DeletePolicy.NEVER,
                enabled = enabled,
            ),
            generated(
                "$app.deltas",
                "$slug/deltas",
                "Incremental Deltas",
                Exporter.WHATSAPP_DELTA,
                DeletePolicy.TEMP,
                enabled = enabled,
            ),
        )
    }

    val sources: List<SourceSpec> = listOf(
        // Camera & gallery (Expert RAW first: most specific prefix wins)
        files("camera.raw", "camera/raw", "Expert RAW", listOf("dcim/expert raw"), setOf("image"), listOf("DCIM/Expert RAW"), enabled = true),
        files("camera.images", "camera", "Images", listOf("dcim/camera"), setOf("image"), enabled = true),
        files("camera.videos", "camera", "Videos", listOf("dcim/camera"), setOf("video"), enabled = true),
        files("screenshots", "screenshots", "Screenshots", listOf("dcim/screenshots", "pictures/screenshots"), setOf("image", "video"), enabled = true),
        files(
            "screen_recordings",
            "screen-recordings",
            "Screen Recordings",
            listOf("dcim/screen recordings", "movies/screenrecords"),
            setOf("video", "image"),
            listOf("DCIM/Screen recordings", "Movies/Screenrecords"),
            enabled = true,
        ),
        // Chat apps
        *whatsappFamily(
            app = "whatsapp",
            slug = "whatsapp",
            packageDir = "Android/media/com.whatsapp/WhatsApp",
            media = "WhatsApp",
            legacy = true,
        ).toTypedArray(),
        *whatsappFamily(
            app = "whatsapp_business",
            slug = "whatsapp-business",
            packageDir = "Android/media/com.whatsapp.w4b/WhatsApp Business",
            media = "WhatsApp Business",
            legacy = false,
        ).toTypedArray(),
        files("telegram.images", "telegram/images", "Images", roots = listOf("Pictures/Telegram")),
        files("telegram.videos", "telegram/videos", "Videos", roots = listOf("Movies/Telegram")),
        files("telegram.audios", "telegram/audios", "Audios"),
        files(
            "telegram.documents",
            "telegram/documents",
            "Documents",
            roots = listOf("Android/media/org.telegram.messenger/Telegram", "Download/Telegram"),
        ),
        generated("telegram.deltas", "telegram/deltas", "Incremental Deltas", Exporter.TELEGRAM_DELTA, DeletePolicy.TEMP),
        // Photo editors & social
        files("editors.lightroom", "editors/lightroom", "Lightroom", listOf("pictures/lightroom"), roots = listOf("Pictures/Lightroom"), enabled = true),
        files("editors.snapseed", "editors/snapseed", "Snapseed", listOf("pictures/snapseed"), roots = listOf("Pictures/Snapseed"), enabled = true),
        files(
            "editors.instagram",
            "editors/instagram",
            "Instagram",
            listOf("pictures/instagram", "movies/instagram"),
            roots = listOf("Pictures/Instagram", "Movies/Instagram"),
        ),
        files(
            "editors.other",
            "editors/other",
            "Restored & Canva",
            listOf("dcim/restored", "pictures/canva", "dcim/100pint"),
            roots = listOf("DCIM/Restored", "Pictures/Canva", "DCIM/100PINT"),
        ),
        // Audio, documents, downloads
        files(
            "recordings",
            "recordings",
            "Recorded Audios",
            listOf(
                "recordings", "voice recorder", "soundrecorder", "callrecordings",
                "music/recordings", "miui/sound_recorder", "audiorecorder", "call",
            ),
            setOf("audio"),
            listOf("Recordings", "Voice Recorder", "SoundRecorder", "CallRecordings", "Music/Recordings"),
            enabled = true,
        ),
        files("documents", "documents", "Documents", listOf("documents"), roots = listOf("Documents"), enabled = true),
        files("downloads.media", "downloads/media", "Images & Videos", listOf("download", "downloads"), setOf("image", "video"), listOf("Download")),
        files("downloads.documents", "downloads/documents", "Documents & PDFs", listOf("download", "downloads"), setOf("document"), listOf("Download")),
        files("downloads.other", "downloads/other", "Other Files", listOf("download", "downloads"), roots = listOf("Download")),
        // Device snapshots (generated exports)
        generated("snapshots.contacts", "snapshots/contacts", "Contacts (.vcf)", Exporter.SNAPSHOT, DeletePolicy.TEMP),
        generated("snapshots.sms", "snapshots/sms", "SMS (.json)", Exporter.SNAPSHOT, DeletePolicy.TEMP),
        generated("snapshots.call_logs", "snapshots/call-logs", "Call Logs (.json)", Exporter.SNAPSHOT, DeletePolicy.TEMP),
    )

    val groups: List<SourceGroup> = listOf(
        SourceGroup("camera", "Camera"),
        SourceGroup("whatsapp", "WhatsApp"),
        SourceGroup("whatsapp.received", "Received"),
        SourceGroup("whatsapp.sent", "Sent"),
        SourceGroup("whatsapp_business", "WhatsApp Business"),
        SourceGroup("whatsapp_business.received", "Received"),
        SourceGroup("whatsapp_business.sent", "Sent"),
        SourceGroup("telegram", "Telegram"),
        SourceGroup("editors", "Photo Editors & Social"),
        SourceGroup("downloads", "Downloads"),
        SourceGroup("snapshots", "Device Snapshots"),
        SourceGroup("uback", "Self-export"),
    )
}
