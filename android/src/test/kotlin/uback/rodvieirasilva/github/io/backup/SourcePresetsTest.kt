package uback.rodvieirasilva.github.io.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcePresetsTest {

    private val available = setOf(
        "camera.images",
        "camera.videos",
        "camera.raw",
        "screenshots",
        "whatsapp.received.images",
        "telegram.images",
        "documents",
    )

    @Test
    fun `gallery keeps only gallery sources that exist`() {
        assertEquals(
            setOf("camera.images", "camera.videos", "camera.raw", "screenshots"),
            SourcePresets.resolve(SourcePresets.GALLERY, available, emptySet()),
        )
        assertEquals(
            setOf("camera.images", "screenshots"),
            SourcePresets.resolve(SourcePresets.GALLERY, setOf("camera.images", "screenshots", "documents"), emptySet()),
        )
    }

    @Test
    fun `gallery plus chats adds chat sources`() {
        assertEquals(
            setOf(
                "camera.images",
                "camera.videos",
                "camera.raw",
                "screenshots",
                "whatsapp.received.images",
                "telegram.images",
            ),
            SourcePresets.resolve(SourcePresets.GALLERY_CHATS, available, emptySet()),
        )
    }

    @Test
    fun `current preset drops unavailable sources`() {
        assertEquals(
            setOf("camera.images", "documents"),
            SourcePresets.resolve(
                SourcePresets.CURRENT,
                available,
                setOf("camera.images", "documents", "not.on.this.phone"),
            ),
        )
    }

    @Test
    fun `chat sources are recognized by prefix`() {
        assertTrue(SourcePresets.isChatSource("whatsapp.databases"))
        assertTrue(SourcePresets.isChatSource("whatsapp_business.deltas"))
        assertTrue(SourcePresets.isChatSource("telegram.deltas"))
        assertFalse(SourcePresets.isChatSource("camera.images"))
    }
}
