package uback.rodvieirasilva.github.io.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.CustomFolderEntry
import uback.rodvieirasilva.github.io.settings.DestinationSettings

class ScheduleDraftTest {

    private val state = AppState(
        destination = DestinationSettings(
            type = "s3",
            host = "https://s3.example.com",
            port = 443,
            share = "bucket",
            basePath = "prefix",
            username = "key",
            password = "secret",
            domain = "eu-west-1",
            parallel = true,
        ),
        whatsappKey = "wa-key",
        enabledSources = setOf("camera.images", "custom.dji-media"),
        mode = "crop",
        limitType = "files",
        limitValue = 5,
        customFolders = listOf(CustomFolderEntry.create("DJI/Media", "DJI")!!),
    )

    @Test
    fun `maps the current settings into a daily window`() {
        val config = ScheduleDraft.build(
            state = state,
            enabled = true,
            hour = 22,
            minute = 15,
            deviceFolder = "phone",
        )

        assertTrue(config.enabled)
        val entry = config.schedules.single()
        assertEquals("daily", entry.id)
        assertEquals(22, entry.hour)
        assertEquals(15, entry.minute)
        assertEquals(state.enabledSources, entry.sourceIds)
        assertEquals(state.enabledSources, config.enabledSourceIds)
        assertEquals("crop", config.mode)
        assertEquals(5, config.batchLimit)
        assertEquals("s3", config.destinationType)
        assertEquals("https://s3.example.com", config.host)
        assertEquals("bucket", config.share)
        assertEquals("prefix", config.basePath)
        assertEquals("key", config.username)
        assertEquals("secret", config.password)
        assertEquals("eu-west-1", config.domain)
        assertEquals("phone", config.deviceFolder)
        assertEquals("wa-key", config.whatsappKey)
        assertEquals("custom.dji-media", config.customFolders.single().id)
    }

    @Test
    fun `all files means an unlimited batch`() {
        val config = ScheduleDraft.build(
            state.copy(limitType = "all"),
            enabled = false,
            hour = 1,
            minute = 2,
            deviceFolder = "phone",
        )
        assertFalse(config.enabled)
        assertEquals(0, config.batchLimit)
    }

    @Test
    fun `hour and minute are clamped`() {
        val config = ScheduleDraft.build(state, true, hour = 99, minute = -5, deviceFolder = "p")
        assertEquals(23, config.schedules.single().hour)
        assertEquals(0, config.schedules.single().minute)
    }

    @Test
    fun `blank whatsapp key is not carried over`() {
        val config = ScheduleDraft.build(state.copy(whatsappKey = " "), true, 3, 0, "p")
        assertNull(config.whatsappKey)
    }

    private fun assertNull(value: Any?) = org.junit.Assert.assertNull(value)
}
