package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedSelectionTest {

    @Test
    fun `create rejects blank names and empty source sets`() {
        assertNull(SavedSelection.create("", setOf("camera.images")))
        assertNull(SavedSelection.create("   ", setOf("camera.images")))
        assertNull(SavedSelection.create("Empty", emptySet()))
    }

    @Test
    fun `create slugs the id from the trimmed name`() {
        val selection = SavedSelection.create("  My Gallery!  ", setOf("camera.images"))

        assertEquals("sel.my-gallery", selection?.id)
        assertEquals("My Gallery!", selection?.name)
        assertEquals(setOf("camera.images"), selection?.sourceIds)
    }

    @Test
    fun `upsert replaces the entry with the same id`() {
        val first = SavedSelection("sel.home", "Home", setOf("camera.images"))
        val second = SavedSelection("sel.work", "Work", setOf("screenshots"))
        val replaced = SavedSelection("sel.home", "Home v2", setOf("camera.videos"))

        val result = SavedSelection.upsert(listOf(first, second), replaced)

        // The replaced entry moves to the end, matching the save action.
        assertEquals(listOf(second, replaced), result)
    }

    @Test
    fun `upsert appends a new id`() {
        val first = SavedSelection("sel.home", "Home", setOf("camera.images"))
        val added = SavedSelection("sel.work", "Work", setOf("screenshots"))

        assertEquals(listOf(first, added), SavedSelection.upsert(listOf(first), added))
    }
}
