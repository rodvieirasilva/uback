package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.discovery.CustomFolderSpec
import uback.rodvieirasilva.github.io.schedule.ScheduleConfig
import uback.rodvieirasilva.github.io.schedule.ScheduleEntry

class ScheduleConfigTest {
    @Test
    fun `json round trip preserves destination and source selection`() {
        val config = ScheduleConfig(
            enabled = true,
            schedules = listOf(
                ScheduleEntry(
                    id = "weekday",
                    days = setOf(1, 3),
                    hour = 22,
                    minute = 30,
                    selectionId = "sel.gallery",
                    sourceIds = setOf("camera.images", "screenshots"),
                    batchLimit = 0,
                    maxRunMinutes = 0,
                    mode = "crop",
                    engine = "rclone",
                    rcloneRoot = true,
                    rcloneVerify = "none",
                    rcloneArgs = listOf("--max-age", "2d"),
                ),
            ),
            wifiOnly = false,
            chargingOnly = true,
            homeSsid = "Home",
            batteryFloorPercent = 35,
            batchLimit = 50,
            rcloneEnabled = true,
            rclonePath = "/data/local/tmp/rclone",
            rcloneRoot = true,
            rcloneArgs = listOf("--transfers", "16"),
            rcloneVerify = "folder",
            rootServiceEnabled = true,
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
    fun `fromMap keeps schedules and destination`() {
        val config = ScheduleConfig.fromMap(
            mapOf(
                "enabled" to true,
                "schedules" to listOf(
                    mapOf(
                        "id" to "s1",
                        "days" to listOf(1, 2),
                        "hour" to 22,
                        "minute" to 15,
                        "sourceSelection" to "sel.gallery",
                        "batchLimit" to 0,
                        "maxRunMinutes" to 90,
                        "mode" to "crop",
                    ),
                ),
                "enabledSourceIds" to listOf("camera.images"),
                "host" to " nas ",
                "share" to " backup ",
            ),
            customFolders = emptyList(),
        )
        assertEquals("s1", config.schedules.single().id)
        assertEquals("sel.gallery", config.schedules.single().selectionId)
        assertEquals(setOf(1, 2), config.schedules.single().days)
        assertEquals(22, config.schedules.single().hour)
        assertEquals(15, config.schedules.single().minute)
        assertEquals(0, config.schedules.single().batchLimit)
        assertEquals(90, config.schedules.single().maxRunMinutes)
        assertEquals("crop", config.schedules.single().mode)
        assertEquals(setOf("camera.images"), config.enabledSourceIds)
        assertEquals("nas", config.host)
        assertEquals("backup", config.share)
        assertEquals("copy", config.mode)
    }
}
