package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomFolderEntryTest {

    @Test
    fun `create normalizes storage paths`() {
        val entry = CustomFolderEntry.create("/sdcard/DJI/Media/", "Drone")!!
        assertEquals("custom.dji-media", entry.id)
        assertEquals("dji-media", entry.slug)
        assertEquals("DJI/Media", entry.relativePath)
        assertEquals("Drone", entry.displayName)

        assertEquals(
            "Pictures/Scans",
            CustomFolderEntry.create("/storage/emulated/0/Pictures/Scans")!!.relativePath,
        )
    }

    @Test
    fun `create falls back to the last segment as name`() {
        assertEquals("Media", CustomFolderEntry.create("DJI/Media")!!.displayName)
    }

    @Test
    fun `create rejects empty paths`() {
        assertNull(CustomFolderEntry.create("   "))
        assertNull(CustomFolderEntry.create("///"))
    }

    @Test
    fun `toSpec maps to the native custom folder`() {
        val spec = CustomFolderEntry.create("DJI/Media", "Drone")!!.toSpec()
        assertEquals("custom.dji-media", spec.id)
        assertEquals("DJI/Media", spec.relativePath)
        assertEquals("custom/dji-media", spec.remoteSubpath)
    }

    @Test
    fun `json round trip keeps entries and drops invalid ones`() {
        val folders = listOf(
            CustomFolderEntry.create("DJI/Media", "Drone")!!,
            CustomFolderEntry.create("Pictures/Scans")!!,
        )
        assertEquals(folders, CustomFolderEntry.decodeList(CustomFolderEntry.encodeList(folders)))
        assertEquals(emptyList<CustomFolderEntry>(), CustomFolderEntry.decodeList("not json"))
        assertEquals(emptyList<CustomFolderEntry>(), CustomFolderEntry.decodeList(null))
        assertTrue(
            CustomFolderEntry.decodeList("""[{"id": "", "relativePath": "x"}]""").isEmpty(),
        )
    }
}
