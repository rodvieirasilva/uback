package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleConfigTest {
    @Test
    fun `json round trip preserves destination and source selection`() {
        val config = ScheduleConfig(
            enabled = true,
            intervalMinutes = 360,
            wifiOnly = false,
            chargingOnly = true,
            homeSsid = "Home",
            batteryFloorPercent = 35,
            batchLimit = 50,
            galleryAutoSync = true,
            sourcePreset = "gallery",
            enabledSourceIds = setOf("camera.images", "screenshots"),
            destinationType = "smb_nas",
            host = "nas.local",
            share = "backup",
            username = "user",
            password = "pw",
            deviceFolder = "pixel",
            customFolders = listOf(
                CustomFolderSpec(
                    id = "custom.dji",
                    relativePath = "DJI/Media",
                    remoteSubpath = "drone",
                    includePatterns = listOf("*.mp4"),
                    mediaKinds = setOf("video"),
                    rootBacked = true,
                    includeHidden = true,
                ),
            ),
        )

        val restored = ScheduleConfig.fromJson(config.toJson().toString())

        assertEquals(config, restored)
    }

    @Test
    fun `invalid json returns null`() {
        assertEquals(null, ScheduleConfig.fromJson("not json"))
    }

    @Test
    fun `isConfigured requires host and share`() {
        assertFalse(ScheduleConfig(host = "nas").isConfigured)
        assertTrue(ScheduleConfig(host = "nas", share = "backup").isConfigured)
    }

    @Test
    fun `fromMap clamps unsafe intervals and keeps source list sorted input`() {
        val config = ScheduleConfig.fromMap(
            mapOf(
                "enabled" to true,
                "intervalMinutes" to 1,
                "enabledSourceIds" to listOf("camera.images"),
                "host" to " nas ",
                "share" to " backup ",
            ),
            customFolders = emptyList(),
        )
        assertEquals(ScheduleConfig.MIN_INTERVAL_MINUTES, config.intervalMinutes)
        assertEquals(setOf("camera.images"), config.enabledSourceIds)
        assertEquals("nas", config.host)
        assertEquals("backup", config.share)
        assertEquals("copy", config.mode)
    }
}
