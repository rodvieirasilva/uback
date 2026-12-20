package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.backup.BackupItemPayload
import uback.rodvieirasilva.github.io.transfer.RclonePlanner

class RclonePlannerTest {
    private fun item(
        id: String,
        localPath: String,
        remoteDirRel: String,
        sourceFolder: String = "services/mailbackup/Maildir",
    ) = BackupItemPayload(
        id = id,
        contentUri = null,
        fileName = localPath.substringAfterLast('/'),
        localPath = localPath,
        sourceFolder = sourceFolder,
        sizeBytes = 10,
        createdAtMs = 1,
        remoteDirRel = remoteDirRel,
    )

    @Test
    fun `mirror items of one source become a single invocation`() {
        val plan = RclonePlanner.plan(
            listOf(
                item("1", "/cache/root_stage/custom.maildir/acc/INBOX/cur/m1", "services/mailbackup/Maildir/acc/INBOX/cur"),
                item("2", "/cache/root_stage/custom.maildir/acc/INBOX/cur/m2", "services/mailbackup/Maildir/acc/INBOX/cur"),
                item("3", "/cache/root_stage/custom.maildir/acc/INBOX/new/m3", "services/mailbackup/Maildir/acc/INBOX/new"),
            ),
        )
        assertEquals(0, plan.unmapped.size)
        val invocation = plan.invocations.single()
        assertEquals("/cache/root_stage/custom.maildir/acc/INBOX", invocation.localRoot)
        assertEquals("services/mailbackup/Maildir/acc/INBOX", invocation.remoteRoot)
        assertEquals(listOf("cur/m1", "cur/m2", "new/m3"), invocation.files)
    }

    @Test
    fun `timestamped snapshots keep the stamp in the remote root`() {
        val plan = RclonePlanner.plan(
            listOf(
                item("1", "/cache/root_stage/custom.data-adb-glance/glance.yml", "services/glance/20261214_000234"),
                item("2", "/cache/root_stage/custom.data-adb-glance/stats.log", "services/glance/20261214_000234"),
            ),
        )
        val invocation = plan.invocations.single()
        assertEquals("/cache/root_stage/custom.data-adb-glance", invocation.localRoot)
        assertEquals("services/glance/20261214_000234", invocation.remoteRoot)
    }

    @Test
    fun `mismatched local and remote trees are unmapped`() {
        val plan = RclonePlanner.plan(
            listOf(
                item("1", "/cache/root_stage/custom.maildir/acc/cur/m1", "services/mailbackup/Maildir/acc/cur"),
                item("2", "/cache/root_stage/custom.maildir/other/cur/m2", "services/mailbackup/Maildir/acc/cur"),
            ),
        )
        assertTrue(plan.invocations.isEmpty())
        assertEquals(2, plan.unmapped.size)
    }

    @Test
    fun `path helpers normalize separators and segment prefixes`() {
        assertEquals("/a/b", RclonePlanner.parentDir("/a/b/c.txt"))
        assertEquals("", RclonePlanner.parentDir("c.txt"))
        assertEquals("a/b", RclonePlanner.commonPrefix(listOf("a/b/c", "a/b/d/e", "a/b")))
        assertEquals("", RclonePlanner.commonPrefix(listOf("a/x", "b/y")))
        assertEquals("c/d", RclonePlanner.relativeToDir("a/b/c/d", "a/b"))
        assertEquals(null, RclonePlanner.relativeToDir("a/x", "a/b"))
    }
}
