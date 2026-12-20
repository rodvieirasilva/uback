package uback.rodvieirasilva.github.io.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceTreeConfigTest {

    private val catalog = setOf(
        "camera.images",
        "screenshots",
        "whatsapp.received.images",
        "whatsapp.databases",
        "whatsapp_business.received.images",
        "telegram.images",
        "services.adguard.data",
    )

    @Test
    fun `no shipped tree means no restriction`() {
        assertNull(SourceTreeConfig.declaredIds(""))
        assertNull(SourceTreeConfig.availableIds(catalog, ""))
        assertNull(SourceTreeConfig.availableIds(catalog, "{broken"))
    }

    @Test
    fun `provider ids keep their subtree`() {
        val raw = """{"providers": [
            {"id": "camera.images"},
            {"id": "whatsapp.received"},
            {"id": "services"}
        ]}"""
        assertEquals(
            setOf("camera.images", "whatsapp.received", "services"),
            SourceTreeConfig.declaredIds(raw),
        )
        assertEquals(
            setOf(
                "camera.images",
                "whatsapp.received.images",
                "services.adguard.data",
            ),
            SourceTreeConfig.availableIds(catalog, raw),
        )
    }

    @Test
    fun `legacy exporters expand chat families`() {
        val raw = """{"exporters": [
            {"type": "app", "id": "camera.images"},
            {"type": "whatsapp", "app": "whatsapp_business", "parts": ["media"]},
            {"type": "telegram", "parts": ["media"]}
        ]}"""
        assertEquals(
            setOf("camera.images", "whatsapp_business", "telegram"),
            SourceTreeConfig.declaredIds(raw),
        )
        assertEquals(
            setOf(
                "camera.images",
                "whatsapp_business.received.images",
                "telegram.images",
            ),
            SourceTreeConfig.availableIds(catalog, raw),
        )
    }

    @Test
    fun `family presence is prefix aware`() {
        val ids = setOf("whatsapp.received.images", "camera.images")
        assertTrue(SourceTreeConfig.hasFamily(ids, "whatsapp"))
        assertFalse(SourceTreeConfig.hasFamily(ids, "telegram"))
        assertFalse(SourceTreeConfig.hasFamily(setOf("whatsapp_business.databases"), "whatsapp"))
        assertTrue(SourceTreeConfig.hasFamily(setOf("whatsapp_business.databases"), "whatsapp_business"))
    }
}
