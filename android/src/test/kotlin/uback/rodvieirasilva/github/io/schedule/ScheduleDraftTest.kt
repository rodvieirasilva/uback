package uback.rodvieirasilva.github.io.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.CustomFolderEntry
import uback.rodvieirasilva.github.io.settings.DestinationSettings
import uback.rodvieirasilva.github.io.settings.RetentionSettings
import uback.rodvieirasilva.github.io.settings.SavedSelection

class ScheduleDraftTest {

    private val state = AppState(
        destinations = listOf(
            DestinationSettings(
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
        ),
        whatsappKey = "wa-key",
        enabledSources = setOf("camera.images", "custom.dji-media"),
        mode = "crop",
        limitType = "files",
        limitValue = 5,
        customFolders = listOf(CustomFolderEntry.create("DJI/Media", "DJI")!!),
        savedSelections = listOf(
            SavedSelection(id = "sel.gallery", name = "Gallery", sourceIds = setOf("camera.images")),
        ),
    )

    @Test
    fun `maps the current settings into the windows`() {
        val config = ScheduleDraft.build(
            state = state,
            enabled = true,
            schedules = listOf(ScheduleEntry(id = "daily", hour = 22, minute = 15)),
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
        assertEquals(RetentionSettings.defaults, config.retention)
    }

    @Test
    fun `a window bound to a selection uses the selection sources`() {
        val entry = ScheduleEntry(id = "s1", selectionId = "sel.gallery")
        val config = ScheduleDraft.build(state, true, listOf(entry), "phone")
        assertEquals(setOf("camera.images"), config.schedules.single().sourceIds)
        assertEquals("sel.gallery", config.schedules.single().selectionId)
    }

    @Test
    fun `an unknown selection falls back to the current sources`() {
        val entry = ScheduleEntry(id = "s1", selectionId = "sel.gone")
        val config = ScheduleDraft.build(state, true, listOf(entry), "phone")
        assertEquals(state.enabledSources, config.schedules.single().sourceIds)
    }

    @Test
    fun `an empty window list still yields one daily window`() {
        val config = ScheduleDraft.build(state, true, emptyList(), "phone")
        assertEquals("daily", config.schedules.single().id)
    }

    @Test
    fun `all files means an unlimited batch`() {
        val config = ScheduleDraft.build(
            state.copy(limitType = "all"),
            enabled = false,
            schedules = listOf(ScheduleEntry(id = "daily", hour = 1, minute = 2)),
            deviceFolder = "phone",
        )
        assertFalse(config.enabled)
        assertEquals(0, config.batchLimit)
    }

    @Test
    fun `time fields are clamped and empty days default to every day`() {
        val entry = ScheduleEntry(id = "x", hour = 99, minute = -5, days = emptySet())
        val config = ScheduleDraft.build(state, true, listOf(entry), "p")
        assertEquals(23, config.schedules.single().hour)
        assertEquals(0, config.schedules.single().minute)
        assertEquals((1..7).toSet(), config.schedules.single().days)
    }

    @Test
    fun `blank whatsapp key is not carried over`() {
        val config = ScheduleDraft.build(
            state.copy(whatsappKey = " "),
            enabled = true,
            schedules = listOf(ScheduleEntry(id = "daily")),
            deviceFolder = "p",
        )
        assertNull(config.whatsappKey)
    }

    @Test
    fun `gates are applied and untouched base fields are preserved`() {
        val base = ScheduleConfig(
            rcloneEnabled = true,
            rclonePath = "/tmp/rclone",
            rcloneArgs = listOf("--transfers", "8"),
            maxRunMinutes = 90,
        )
        val config = ScheduleDraft.build(
            state = state,
            enabled = true,
            schedules = listOf(ScheduleEntry(id = "daily")),
            deviceFolder = "phone",
            gates = AutomationGates(
                wifiOnly = false,
                chargingOnly = true,
                homeSsid = "  Home  ",
                batteryFloorPercent = 55,
                galleryAutoSync = true,
            ),
            base = base,
        )
        assertFalse(config.wifiOnly)
        assertTrue(config.chargingOnly)
        assertEquals("Home", config.homeSsid)
        assertEquals(55, config.batteryFloorPercent)
        assertTrue(config.galleryAutoSync)
        // Fields the Automation card does not edit survive a save.
        assertTrue(config.rcloneEnabled)
        assertEquals("/tmp/rclone", config.rclonePath)
        assertEquals(listOf("--transfers", "8"), config.rcloneArgs)
        assertEquals(90, config.maxRunMinutes)
    }

    @Test
    fun `gates are normalized`() {
        val gates = AutomationGates(homeSsid = " Home ", batteryFloorPercent = 150).normalized()
        assertEquals("Home", gates.homeSsid)
        assertEquals(100, gates.batteryFloorPercent)
        assertEquals(0, AutomationGates(batteryFloorPercent = -5).normalized().batteryFloorPercent)
    }

    @Test
    fun `new windows get the next free id`() {
        assertEquals("s1", ScheduleDraft.nextId(emptyList()))
        assertEquals(
            "s3",
            ScheduleDraft.nextId(listOf(ScheduleEntry("daily"), ScheduleEntry("s2"))),
        )
    }
}
