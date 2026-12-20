package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.transfer.RcloneBackup

class RcloneBackupTest {
    @Test
    fun `remote spec puts the share first and trims slashes`() {
        assertEquals(
            "nas:nas/safe/local/phone/services/mailbackup/Maildir",
            RcloneBackup.remoteSpec(
                remote = "nas",
                share = "nas",
                basePath = "/safe/local/phone/",
                sub = "/services/mailbackup/Maildir",
            ),
        )
        assertEquals("nas:backup", RcloneBackup.remoteSpec("nas", "backup", "", ""))
    }

    @Test
    fun `config renders the smb remote without credentials in cleartext`() {
        val config = RcloneBackup.renderConfig(
            remote = "nas",
            host = "192.168.15.18",
            port = 445,
            user = "rvsil",
            obscuredPass = "obscured",
        )
        assertTrue(config.contains("[nas]"))
        assertTrue(config.contains("type = smb"))
        assertTrue(config.contains("host = 192.168.15.18"))
        assertTrue(config.contains("user = rvsil"))
        assertTrue(config.contains("pass = obscured"))
        assertFalse(config.contains("port ="))
    }

    @Test
    fun `exit codes treat nothing-transferred as success`() {
        assertTrue(RcloneBackup.isSuccess(0))
        assertTrue(RcloneBackup.isSuccess(9))
        assertFalse(RcloneBackup.isSuccess(1))
        assertFalse(RcloneBackup.isSuccess(5))
    }

    @Test
    fun `json log events expose the written objects`() {
        val copied = RcloneBackup.parseEvent(
            """{"level":"info","msg":"Copied (new)","object":"INBOX/cur/m1","size":10}""",
        )
        assertEquals("Copied (new)", copied?.first)
        assertEquals("INBOX/cur/m1", copied?.second)
        assertTrue(RcloneBackup.isWritten(copied!!.first))
        val unchanged = RcloneBackup.parseEvent(
            """{"level":"info","msg":"Unchanged","object":"INBOX/cur/m2"}""",
        )
        assertFalse(RcloneBackup.isWritten(unchanged!!.first))
        assertNull(RcloneBackup.parseEvent("not json"))
    }
}
