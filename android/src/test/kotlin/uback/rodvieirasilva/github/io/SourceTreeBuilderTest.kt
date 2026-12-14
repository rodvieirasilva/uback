package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.backup.SourceTreeBuilder

class SourceTreeBuilderTest {

    @Test
    fun `flat catalog ids become a tree`() {
        val tree = SourceTreeBuilder.build()
        val camera = tree.first { it.id == "camera" }
        assertEquals(setOf("camera.raw", "camera.images", "camera.videos"), camera.leafIds)

        val whatsapp = tree.first { it.id == "whatsapp" }
        assertEquals(
            setOf(
                "whatsapp.received.images",
                "whatsapp.received.videos",
                "whatsapp.received.audios",
                "whatsapp.received.documents",
                "whatsapp.sent.images",
                "whatsapp.sent.videos",
                "whatsapp.sent.audios",
                "whatsapp.sent.documents",
                "whatsapp.databases",
                "whatsapp.deltas",
            ),
            whatsapp.leafIds,
        )
    }

    @Test
    fun `top-level order follows the catalog`() {
        val ids = SourceTreeBuilder.build().map { it.id }
        assertEquals(
            listOf(
                "camera",
                "screenshots",
                "screen_recordings",
                "whatsapp",
                "whatsapp_business",
                "telegram",
                "editors",
                "recordings",
                "documents",
                "downloads",
                "snapshots",
            ),
            ids,
        )
    }

    @Test
    fun `leaves and groups are distinct`() {
        val tree = SourceTreeBuilder.build()
        assertTrue(tree.first { it.id == "documents" }.isLeaf)
        assertTrue(tree.first { it.id == "screenshots" }.isLeaf)
        assertFalse(tree.first { it.id == "camera" }.isLeaf)
        assertFalse(tree.first { it.id == "snapshots" }.isLeaf)
        assertEquals(setOf("snapshots.contacts", "snapshots.sms", "snapshots.call_logs"), tree.first { it.id == "snapshots" }.leafIds)
    }

    @Test
    fun `labels come from the catalog`() {
        assertEquals("WhatsApp", SourceCatalog.displayName("whatsapp"))
        assertEquals("Received", SourceCatalog.displayName("whatsapp.received"))
        assertEquals("WhatsApp Business", SourceCatalog.displayName("whatsapp_business"))
        assertEquals("Screen Recordings", SourceCatalog.displayName("screen_recordings"))
        assertEquals("Expert RAW", SourceCatalog.displayName("camera.raw"))
        assertEquals("Images", SourceCatalog.displayName("whatsapp.received.images"))
        assertEquals("Chat Databases", SourceCatalog.displayName("whatsapp.databases"))
        // Unknown ids still render something readable.
        assertEquals("Unknown", SourceCatalog.displayName("some.unknown"))
    }
}
