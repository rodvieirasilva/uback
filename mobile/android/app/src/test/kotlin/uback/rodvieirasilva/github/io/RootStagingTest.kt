package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RootStagingTest {
    @get:Rule
    val tmp = TemporaryFolder()
    @Test
    fun `shell quoting wraps plain paths`() {
        assertEquals("'/data/adb/waxum'", RootStaging.shellQuote("/data/adb/waxum"))
    }

    @Test
    fun `shell quoting escapes embedded single quotes`() {
        assertEquals("'/data/it'\\''s here'", RootStaging.shellQuote("/data/it's here"))
    }

    @Test
    fun `snapshot dir is timestamped and keeps the relative structure`() {
        assertEquals(
            "services/adguardhome/data/20261213_140500/backups",
            RootStaging.snapshotDir(
                "services/adguardhome/data",
                "20261213_140500",
                "backups",
            ),
        )
        assertEquals(
            "services/sshd/etc/20261213_140500",
            RootStaging.snapshotDir("/services/sshd/etc/", "20261213_140500"),
        )
    }

    @Test
    fun `stable layout mirrors the source tree without a stamp`() {
        assertEquals(
            "services/mailbackup/Maildir/INBOX/cur",
            RootStaging.sourceDir(
                "services/mailbackup/Maildir",
                "20261213_210000",
                "INBOX/cur",
                snapshot = false,
            ),
        )
        assertEquals(
            "services/mailbackup/Maildir/20261213_210000/INBOX/cur",
            RootStaging.sourceDir(
                "services/mailbackup/Maildir",
                "20261213_210000",
                "INBOX/cur",
                snapshot = true,
            ),
        )
    }

    @Test
    fun `tar command stages the whole dir, one file, or a file list`() {
        assertEquals(
            "tar -cf - -C '/data/adb/waxum' .",
            RootStaging.tarCommand("/data/adb/waxum", null, null),
        )
        assertEquals(
            "tar -cf - -C '/data/adb/mailbackup' 'accounts.json'",
            RootStaging.tarCommand("/data/adb/mailbackup", "accounts.json", null),
        )
        assertEquals(
            "cd '/data/adb/mailbackup/Maildir' && tar -cf - -T '/tmp/stage.files'",
            RootStaging.tarCommand(
                "/data/adb/mailbackup/Maildir",
                null,
                File("/tmp/stage.files"),
            ),
        )
    }

    @Test
    fun `clear dir removes the staged tree`() {
        val staging = tmp.newFolder("root_stage")
        val nested = File(staging, "maildir/INBOX/cur")
        nested.mkdirs()
        File(nested, "m1").writeText("mail")
        RootStaging.clearDir(staging)
        assertFalse(staging.exists())
    }

    @Test
    fun `failed or cancelled run wipes staging without advancing the boundary`() {
        val staging = tmp.newFolder("root_stage")
        val marks = tmp.newFolder("root_marks")
        File(staging, "maildir/INBOX/cur").mkdirs()
        RootStaging.markStaged("custom.maildir", 1_000L)

        RootStaging.finish(staging, marks, commitBoundaries = false)

        assertFalse(staging.exists())
        assertEquals(0, marks.list()?.size ?: 0)
    }

    @Test
    fun `completed run commits the boundary and wipes staging`() {
        val staging = tmp.newFolder("root_stage")
        val marks = tmp.newFolder("root_marks")
        File(staging, "maildir/INBOX/cur").mkdirs()
        RootStaging.markStaged("custom.maildir", 1_000L)

        RootStaging.finish(staging, marks, commitBoundaries = true)

        assertFalse(staging.exists())
        val mark = File(marks, "custom.maildir")
        assertEquals("1000", mark.readText())
        assertEquals(1_000L, mark.lastModified())
    }
}
