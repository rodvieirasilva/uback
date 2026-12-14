package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Test

class RootStagingTest {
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
}
