package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Invariants of the single source catalog (docs/SOURCES.md).
 */
class SourceCatalogTest {

    @Test
    fun `every source id is declared once`() {
        val ids = SourceCatalog.sources.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `derived sets do not overlap`() {
        val fileIds = SourceCatalog.fileIds
        val snapshotIds = SourceCatalog.snapshotIds
        val deltaIds = SourceCatalog.deltaIds
        assertTrue(fileIds.intersect(snapshotIds).isEmpty())
        assertTrue(fileIds.intersect(deltaIds).isEmpty())
        assertTrue(snapshotIds.intersect(deltaIds).isEmpty())
    }

    @Test
    fun `read-only sources are exactly the chat databases`() {
        assertEquals(
            setOf("whatsapp.databases", "whatsapp_business.databases"),
            SourceCatalog.readOnlyIds,
        )
        SourceCatalog.readOnlyIds.forEach { id ->
            assertEquals(
                SourceCatalog.DeletePolicy.NEVER,
                SourceCatalog.deletePolicy(id),
            )
        }
    }

    @Test
    fun `generated exporters are not deletable as user files`() {
        (SourceCatalog.deltaIds + SourceCatalog.snapshotIds).forEach { id ->
            assertEquals(
                "generated file $id must be temp",
                SourceCatalog.DeletePolicy.TEMP,
                SourceCatalog.deletePolicy(id),
            )
        }
    }

    @Test
    fun `every rule points at a declared spec`() {
        SourceCatalog.rules.forEach { rule ->
            assertNotNull("rule for ${rule.sourceId}", SourceCatalog.byId(rule.sourceId))
            assertTrue("rule for ${rule.sourceId} needs a prefix", rule.prefixes.isNotEmpty())
        }
    }

    @Test
    fun `default-enabled ids are all declared`() {
        SourceCatalog.enabledByDefaultIds.forEach { id ->
            assertNotNull("default-enabled $id", SourceCatalog.byId(id))
        }
        assertTrue(SourceCatalog.enabledByDefaultIds.contains("camera.images"))
        assertTrue(SourceCatalog.enabledByDefaultIds.contains("whatsapp.deltas"))
    }

    @Test
    fun `direct scan roots are pinned`() {
        // Every root is owned by a source; the walk dedupes shared folders.
        assertEquals(
            setOf(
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
            ),
            SourceCatalog.scanRootPaths.toSet(),
        )
    }
}
