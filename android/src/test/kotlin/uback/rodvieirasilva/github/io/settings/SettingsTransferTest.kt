package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTransferTest {

    private val current = AppState(
        destination = DestinationSettings(
            type = "smb_nas",
            host = "nas",
            share = "backup",
            username = "user",
            password = "kept-in-keystore",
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
                destination = current.destination.copy(host = "other-nas", parallel = true),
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
}
