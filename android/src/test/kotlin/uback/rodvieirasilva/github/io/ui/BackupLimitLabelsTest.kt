package uback.rodvieirasilva.github.io.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import uback.rodvieirasilva.github.io.backup.BackupLimit

class BackupLimitLabelsTest {

    @Test
    fun `limit chips name the end of the library they keep`() {
        assertEquals("All", limitTypeLabel(BackupLimit.TYPE_ALL))
        assertEquals("Oldest files", limitTypeLabel(BackupLimit.TYPE_FILES))
        assertEquals("Oldest MB", limitTypeLabel(BackupLimit.TYPE_MEGABYTES))
        assertEquals("Recent days", limitTypeLabel(BackupLimit.TYPE_RECENT_DAYS))
    }

    @Test
    fun `scanning has its own progress label`() {
        assertEquals("Scanning sources…", stateLabel("running", "scanning"))
        assertEquals("Backing up… uploading", stateLabel("running", "uploading"))
    }
}
