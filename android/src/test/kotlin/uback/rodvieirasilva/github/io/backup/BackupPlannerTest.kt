package uback.rodvieirasilva.github.io.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.discovery.DiscoveredMediaItem

class BackupPlannerTest {

    private val now = 1_700_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    private fun item(id: String, ageDays: Long, size: Long, snapshot: Boolean = false) =
        DiscoveredMediaItem(
            id = id,
            contentUri = null,
            fileName = "$id.bin",
            localPath = "/tmp/$id.bin",
            sourceId = "camera.images",
            sourceFolder = "camera",
            sizeBytes = size,
            createdAtMs = now - ageDays * day,
            mimeType = "image/jpeg",
            isSnapshot = snapshot,
        )

    private val items = listOf(
        item("newest", ageDays = 1, size = 30),
        item("oldest", ageDays = 10, size = 20),
        item("middle", ageDays = 5, size = 10),
    )

    @Test
    fun `unlimited is oldest first`() {
        assertEquals(listOf("oldest", "middle", "newest"), BackupPlanner.plan(items, null, now).map { it.id })
        assertEquals(
            listOf("oldest", "middle", "newest"),
            BackupPlanner.plan(items, BackupLimit.from("all", 0), now).map { it.id },
        )
    }

    @Test
    fun `files caps globally at the oldest N`() {
        assertEquals(
            listOf("oldest", "middle"),
            BackupPlanner.plan(items, BackupLimit(maxFiles = 2), now).map { it.id },
        )
    }

    @Test
    fun `megabytes stops at the budget but always keeps one file`() {
        // oldest(20) + middle(10) = 30 <= 35, newest(30) would exceed.
        assertEquals(
            listOf("oldest", "middle"),
            BackupPlanner.plan(items, BackupLimit(maxBytes = 35), now).map { it.id },
        )
        // Budget smaller than the oldest file: still one file.
        assertEquals(
            listOf("oldest"),
            BackupPlanner.plan(items, BackupLimit(maxBytes = 1), now).map { it.id },
        )
    }

    @Test
    fun `recent days keeps the window and snapshots, newest first`() {
        val withSnapshot = items + item("snapshot", ageDays = 99, size = 5, snapshot = true)
        assertEquals(
            listOf("newest", "middle", "snapshot"),
            BackupPlanner.plan(withSnapshot, BackupLimit(recentDays = 7), now).map { it.id },
        )
    }

    @Test
    fun `zero values mean nothing to back up`() {
        assertTrue(BackupPlanner.plan(items, BackupLimit(maxFiles = 0), now).isEmpty())
        assertTrue(BackupPlanner.plan(items, BackupLimit(maxBytes = 0), now).isEmpty())
        assertTrue(BackupPlanner.plan(items, BackupLimit(recentDays = 0), now).isEmpty())
    }

    @Test
    fun `from maps types and clamps values`() {
        assertNull(BackupLimit.from("all", 10))
        assertNull(BackupLimit.from("unknown", 10))
        assertEquals(3, BackupLimit.from("files", 3)!!.maxFiles)
        assertEquals(1, BackupLimit.from("files", -2)!!.maxFiles)
        assertEquals(2 * 1024L * 1024L, BackupLimit.from("megabytes", 2)!!.maxBytes)
        assertEquals(30, BackupLimit.from("recentDays", 30)!!.recentDays)
        assertEquals("MB", BackupLimit.unit("megabytes"))
    }
}
