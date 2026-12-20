package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTransferTest {

    private val current = AppState(
        destinations = listOf(
            DestinationSettings(
                type = "smb_nas",
                host = "nas",
                share = "backup",
                username = "user",
                password = "kept-in-keystore",
            ),
        ),
        whatsappKey = "kept-whatsapp-key",
        enabledSources = setOf("camera.images"),
    )

    @Test
    fun `export never writes secrets`() {
        val raw = SettingsTransfer.encode(current)
        assertFalse(raw.contains("kept-in-keystore"))
        assertFalse(raw.contains("kept-whatsapp-key"))
        assertTrue(raw.contains(SettingsTransfer.secretMarker))
    }

    @Test
    fun `import restores settings and keeps current secrets`() {
        val raw = SettingsTransfer.encode(
            current.copy(
                destinations = listOf(
                    current.destination.copy(host = "other-nas", parallel = true),
                ),
                enabledSources = setOf("dji"),
                mode = "crop",
                limitType = "files",
                limitValue = 3,
                deviceFolder = "phone",
                customFolders = listOf(CustomFolderEntry.create("DJI/Media", "Drone")!!),
                savedSelections = listOf(SavedSelection.create("Mine", setOf("dji"))!!),
            ),
        )

        val imported = SettingsTransfer.decode(raw, current).getOrThrow()
        assertEquals("other-nas", imported.destination.host)
        assertTrue(imported.destination.parallel)
        assertEquals("kept-in-keystore", imported.destination.password)
        assertEquals("kept-whatsapp-key", imported.whatsappKey)
        assertEquals(setOf("dji"), imported.enabledSources)
        assertEquals("crop", imported.mode)
        assertEquals("files", imported.limitType)
        assertEquals(3, imported.limitValue)
        assertEquals("phone", imported.deviceFolder)
        assertEquals("custom.dji-media", imported.customFolders.single().id)
        assertEquals("sel.mine", imported.savedSelections.single().id)
    }

    @Test
    fun `import rejects unknown schema and bad json`() {
        assertTrue(
            SettingsTransfer.decode("""{"schema_version": 99}""", current).isFailure,
        )
        assertTrue(SettingsTransfer.decode("not json", current).isFailure)
    }

    @Test
    fun `import clamps mode and limit to valid values`() {
        val imported = SettingsTransfer.decode(
            """{"schema_version": 1, "mode": "magic", "limit_type": "weird", "limit_value": -5}""",
            current,
        ).getOrThrow()
        assertEquals(current.mode, imported.mode)
        assertEquals(current.limitType, imported.limitType)
        assertEquals(0, imported.limitValue)
    }

    @Test
    fun `expanded tree nodes round-trip`() {
        val state = AppState(expandedSources = setOf("whatsapp", "camera.images"))
        val decoded = SettingsTransfer.decode(SettingsTransfer.encode(state), AppState()).getOrThrow()
        assertEquals(setOf("whatsapp", "camera.images"), decoded.expandedSources)
    }

    @Test
    fun `customised expansion round-trips as empty, not as default`() {
        val state = AppState(expandedSources = emptySet())
        val decoded = SettingsTransfer.decode(SettingsTransfer.encode(state), AppState()).getOrThrow()
        assertEquals(emptySet<String>(), decoded.expandedSources)
    }

    @Test
    fun `unset expansion stays unset`() {
        val decoded = SettingsTransfer.decode(
            SettingsTransfer.encode(AppState(expandedSources = null)),
            AppState(expandedSources = setOf("camera")),
        ).getOrThrow()
        assertNull(decoded.expandedSources)
    }

    @Test
    fun `multiple destinations and retention round-trip`() {
        val state = AppState(
            destinations = listOf(
                DestinationSettings(id = "nas", name = "NAS", host = "nas", share = "a", password = "p1"),
                DestinationSettings(
                    id = "cloud",
                    name = "Cloud",
                    enabled = false,
                    type = "s3",
                    host = "https://s3.example.com",
                    share = "bucket",
                    password = "p2",
                ),
            ),
            retention = RetentionSettings.defaults + (RetentionSettings.SMS to 20),
        )
        val decoded = SettingsTransfer.decode(SettingsTransfer.encode(state), state).getOrThrow()
        assertEquals(listOf("nas", "cloud"), decoded.destinations.map { it.id })
        assertEquals(listOf("p1", "p2"), decoded.destinations.map { it.password })
        assertEquals(false, decoded.destinations[1].enabled)
        assertEquals(20, decoded.retention[RetentionSettings.SMS])
    }

    @Test
    fun `legacy single destination imports into the first entry`() {
        val raw = """{"schema_version":1,"destination":{"host":"old-nas","share":"old"}}"""
        val current = AppState(
            destinations = listOf(
                DestinationSettings(id = "primary", password = "kept"),
                DestinationSettings(id = "extra", host = "extra"),
            ),
        )
        val decoded = SettingsTransfer.decode(raw, current).getOrThrow()
        assertEquals("old-nas", decoded.destinations.first().host)
        assertEquals("kept", decoded.destinations.first().password)
        assertEquals(listOf("primary", "extra"), decoded.destinations.map { it.id })
    }

    @Test
    fun `documents without the key keep the current expansion`() {
        val raw = """{"schema_version":1,"generator":"uback"}"""
        val decoded = SettingsTransfer.decode(raw, AppState(expandedSources = setOf("camera"))).getOrThrow()
        assertEquals(setOf("camera"), decoded.expandedSources)
    }
}
