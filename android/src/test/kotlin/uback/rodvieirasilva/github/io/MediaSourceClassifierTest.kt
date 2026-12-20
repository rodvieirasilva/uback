package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uback.rodvieirasilva.github.io.discovery.ClassifiedSource
import uback.rodvieirasilva.github.io.discovery.CustomFolderSpec
import uback.rodvieirasilva.github.io.discovery.MediaSourceClassifier

/**
 * Characterization tests for the built-in source catalog.
 *
 * These pin today's ids, destinations and classifier results as literals so the
 * data-driven refactor (docs/SOURCES.md) cannot silently change user-visible
 * source ids or remote sub-paths. They are intentionally verbose: update them
 * only when the change is deliberate.
 */
class MediaSourceClassifierTest {

    @Test
    fun `built-in file source ids are pinned`() {
        assertEquals(
            setOf(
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
            ),
            MediaSourceClassifier.BUILTIN_FILE_SOURCE_IDS,
        )
    }

    @Test
    fun `special source sets are pinned`() {
        assertEquals(
            setOf("snapshots.contacts", "snapshots.sms", "snapshots.call_logs"),
            MediaSourceClassifier.SNAPSHOT_SOURCE_IDS,
        )
        assertEquals(
            setOf("whatsapp.deltas", "whatsapp_business.deltas", "telegram.deltas"),
            MediaSourceClassifier.DELTA_SOURCE_IDS,
        )
        assertEquals(
            setOf("whatsapp.databases", "whatsapp_business.databases"),
            MediaSourceClassifier.READ_ONLY_SOURCE_IDS,
        )
        assertEquals(
            MediaSourceClassifier.BUILTIN_FILE_SOURCE_IDS +
                MediaSourceClassifier.SNAPSHOT_SOURCE_IDS +
                MediaSourceClassifier.DELTA_SOURCE_IDS,
            MediaSourceClassifier.ALL_BUILTIN_SOURCE_IDS,
        )
    }

    @Test
    fun `media folders classify to their pinned source and destination`() {
        assertClassified("camera.images", "camera", rel = "DCIM/Camera", kind = "image")
        assertClassified("camera.videos", "camera", rel = "DCIM/Camera", kind = "video")
        assertClassified("camera.raw", "camera/raw", rel = "DCIM/Expert RAW", kind = "image")
        assertClassified("screenshots", "screenshots", rel = "DCIM/Screenshots", kind = "video")
        assertClassified("screenshots", "screenshots", rel = "Pictures/Screenshots", kind = "image")
        assertClassified("screen_recordings", "screen-recordings", rel = "DCIM/Screen recordings", kind = "video")
        assertClassified("screen_recordings", "screen-recordings", rel = "Movies/Screenrecords", kind = "image")
        assertClassified("editors.lightroom", "editors/lightroom", rel = "Pictures/Lightroom")
        assertClassified("editors.snapseed", "editors/snapseed", rel = "Pictures/Snapseed")
        assertClassified("editors.instagram", "editors/instagram", rel = "Pictures/Instagram")
        assertClassified("editors.other", "editors/other", rel = "DCIM/Restored")
        assertClassified("recordings", "recordings", rel = "Recordings", kind = "audio")
        assertClassified("recordings", "recordings", rel = "Voice Recorder", kind = "audio")
        assertClassified("documents", "documents", rel = "Documents", kind = "document")
        assertClassified("downloads.media", "downloads/media", rel = "Download", kind = "image")
        assertClassified("downloads.documents", "downloads/documents", rel = "Download", kind = "document")
        assertClassified("downloads.other", "downloads/other", rel = "Download", kind = "audio")
    }

    @Test
    fun `absolute paths normalize to their parent directory`() {
        assertClassified(
            "camera.images",
            "camera",
            rel = null,
            abs = "/storage/emulated/0/DCIM/Camera/IMG_0001.jpg",
        )
        assertClassified(
            "screenshots",
            "screenshots",
            rel = null,
            abs = "/sdcard/DCIM/Screenshots/shot.png",
        )
    }

    @Test
    fun `whatsapp trees classify by direction and kind`() {
        val media = "Android/media/com.whatsapp/WhatsApp/Media"
        assertClassified("whatsapp.received.images", "whatsapp/received/images", rel = "$media/WhatsApp Images")
        assertClassified("whatsapp.sent.images", "whatsapp/sent/images", rel = "$media/WhatsApp Images/Sent")
        assertClassified("whatsapp.received.videos", "whatsapp/received/videos", rel = "$media/WhatsApp Video", kind = "video")
        assertClassified("whatsapp.sent.videos", "whatsapp/sent/videos", rel = "$media/WhatsApp Video/Sent", kind = "video")
        assertClassified("whatsapp.received.audios", "whatsapp/received/audios", rel = "$media/WhatsApp Voice Notes", kind = "audio")
        assertClassified("whatsapp.received.audios", "whatsapp/received/audios", rel = "$media/WhatsApp Audio", kind = "audio")
        assertClassified("whatsapp.sent.audios", "whatsapp/sent/audios", rel = "$media/WhatsApp Audio/Sent", kind = "audio")
        assertClassified("whatsapp.received.documents", "whatsapp/received/documents", rel = "$media/WhatsApp Documents", kind = "document")
        assertClassified("whatsapp.databases", "whatsapp/databases", rel = "Android/media/com.whatsapp/WhatsApp/Databases", kind = "other")
        assertClassified("whatsapp.databases", "whatsapp/backups", rel = "Android/media/com.whatsapp/WhatsApp/Backups", kind = "other")
    }

    @Test
    fun `whatsapp business is the same tree with its own prefix`() {
        val media = "Android/media/com.whatsapp.w4b/WhatsApp Business/Media"
        assertClassified(
            "whatsapp_business.received.images",
            "whatsapp-business/received/images",
            rel = "$media/WhatsApp Business Images",
        )
        assertClassified(
            "whatsapp_business.databases",
            "whatsapp-business/databases",
            rel = "Android/media/com.whatsapp.w4b/WhatsApp Business/Databases",
            kind = "other",
        )
    }

    @Test
    fun `telegram media classifies by folder and kind`() {
        assertClassified("telegram.images", "telegram/images", rel = "Android/media/org.telegram.messenger/Telegram/Telegram Images")
        assertClassified("telegram.videos", "telegram/videos", rel = "Telegram/Telegram Video", kind = "video")
        assertClassified("telegram.audios", "telegram/audios", rel = "Telegram/Telegram Audio", kind = "audio")
        assertClassified("telegram.documents", "telegram/documents", rel = "Telegram/Telegram Documents", kind = "document")
    }

    @Test
    fun `chat media rules keep their kind guards and marker priority`() {
        val media = "Android/media/com.whatsapp/WhatsApp/Media"
        // A folder marker only matches the kind it guards.
        assertNull(MediaSourceClassifier.classify("$media/WhatsApp Images", null, "video"))
        assertNull(MediaSourceClassifier.classify("$media/WhatsApp Voice Notes", null, "image"))
        // Documents accept any kind.
        assertClassified(
            "whatsapp.received.documents",
            "whatsapp/received/documents",
            rel = "$media/WhatsApp Documents",
            kind = "image",
        )
        // Telegram: the folder marker wins over the kind, and unknown folders fall back to documents.
        assertClassified(
            "telegram.documents",
            "telegram/documents",
            rel = "Telegram/Telegram Documents",
            kind = "image",
        )
        assertClassified(
            "telegram.documents",
            "telegram/documents",
            rel = "Telegram/Some Unknown Folder",
            kind = "other",
        )
    }

    @Test
    fun `custom folders win over built-in rules`() {
        val custom = CustomFolderSpec(
            id = "custom.dji",
            relativePath = "DCIM/Camera",
            remoteSubpath = "custom/dji",
        )
        assertClassified(
            "custom.dji",
            "custom/dji",
            rel = "DCIM/Camera",
            custom = listOf(custom),
        )
    }

    @Test
    fun `a custom folder that does not match falls through to built-ins`() {
        val custom = CustomFolderSpec(
            id = "custom.dji",
            relativePath = "DJI/Media",
            remoteSubpath = "custom/dji",
        )
        assertClassified("camera.images", "camera", rel = "DCIM/Camera", custom = listOf(custom))
    }

    @Test
    fun `chat rules cover the remaining markers and kind guards`() {
        val media = "Android/media/com.whatsapp/WhatsApp/Media"
        assertClassified(
            "whatsapp.sent.documents",
            "whatsapp/sent/documents",
            rel = "$media/WhatsApp Documents/Sent",
            kind = "document",
        )
        assertNull(MediaSourceClassifier.classify("$media/WhatsApp Voice Notes", null, "video"))
        assertNull(MediaSourceClassifier.classify("$media/WhatsApp Audio", null, "image"))
        assertClassified(
            "whatsapp_business.sent.audios",
            "whatsapp-business/sent/audios",
            rel = "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Audio/Sent",
            kind = "audio",
        )
        assertClassified("whatsapp.databases", "whatsapp/databases", rel = "WhatsApp/Databases", kind = "other")
    }

    @Test
    fun `telegram kind rules keep their priority order`() {
        assertClassified("telegram.videos", "telegram/videos", rel = "Telegram/Telegram Images", kind = "video")
        assertClassified("telegram.audios", "telegram/audios", rel = "Telegram/Whatever", kind = "audio")
        assertClassified("telegram.images", "telegram/images", rel = "Telegram/Whatever", kind = "image")
        assertClassified("telegram.documents", "telegram/documents", rel = "Telegram/Whatever", kind = "document")
    }

    @Test
    fun `unknown and empty paths classify to nothing`() {
        assertNull(MediaSourceClassifier.classify(null, null, "image"))
        assertNull(MediaSourceClassifier.classify("", "", "image"))
        assertNull(MediaSourceClassifier.classify("Some/Unknown/Folder", null, "image"))
    }

    private fun assertClassified(
        expectedId: String,
        expectedRemote: String,
        rel: String?,
        abs: String? = null,
        kind: String = "image",
        custom: List<CustomFolderSpec> = emptyList(),
    ) {
        val result = MediaSourceClassifier.classify(rel, abs, kind, custom)
        assertEquals(
            "path=$rel abs=$abs kind=$kind",
            ClassifiedSource(expectedId, expectedRemote),
            result,
        )
    }
}
