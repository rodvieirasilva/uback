package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `advanced options reach the spec and survive json`() {
        val entry = CustomFolderEntry.create("DJI/Media", "Drone")!!.copy(
            includePatterns = listOf("*.mp4", "IMG_*"),
            includeHidden = true,
            snapshot = false,
            formatter = "template",
            template = "{destination}/{name}",
            retention = 3,
        )
        val spec = entry.toSpec()
        assertEquals(listOf("*.mp4", "IMG_*"), spec.includePatterns)
        assertTrue(spec.includeHidden)
        assertFalse(spec.snapshot)
        assertEquals("template", spec.formatter)
        assertEquals("{destination}/{name}", spec.template)
        assertEquals(3, spec.retention)

        val restored = CustomFolderEntry.decodeList(CustomFolderEntry.encodeList(listOf(entry))).single()
        assertEquals(entry, restored)
    }

    @Test
    fun `patterns parse from a comma separated list`() {
        assertEquals(listOf("*.mp4", "IMG_*"), CustomFolderEntry.parsePatterns(" *.mp4 , IMG_* ,, "))
        assertEquals(emptyList<String>(), CustomFolderEntry.parsePatterns("  "))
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
