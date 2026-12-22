package uback.rodvieirasilva.github.io.backup

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupControllerProgressTest {

    @Test
    fun `scanning progress is visible before discovery`() {
        val progress = scanningProgress()

        assertEquals("running", progress["state"])
        assertEquals("scanning", progress["stage"])
        assertEquals("Preparing", progress["destination"])
        assertEquals("", progress["currentFile"])
    }

    @Test
    fun `cancelled progress leaves the scanning state`() {
        val progress = cancelledProgress()

        assertEquals("cancelled", progress["state"])
        assertEquals("cancelled", progress["stage"])
        assertEquals("", progress["destination"])
    }
}
