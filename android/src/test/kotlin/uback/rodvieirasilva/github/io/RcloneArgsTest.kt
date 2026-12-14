package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.transfer.RcloneArgs

class RcloneArgsTest {
    @Test
    fun `engine falls back to smb unless the job, config and build all allow rclone`() {
        assertEquals("rclone", RcloneArgs.resolveEngine("rclone", true, true))
        assertEquals("smb", RcloneArgs.resolveEngine("rclone", false, true))
        assertEquals("smb", RcloneArgs.resolveEngine("rclone", true, false))
        assertEquals("smb", RcloneArgs.resolveEngine("smb", true, true))
        assertEquals("smb", RcloneArgs.resolveEngine(null, true, true))
    }

    @Test
    fun `root flag precedence is job then global then false`() {
        assertTrue(RcloneArgs.useRoot(true, false))
        assertTrue(RcloneArgs.useRoot(null, true))
        assertTrue(RcloneArgs.useRoot(false, true).not())
        assertFalse(RcloneArgs.useRoot(null, false))
    }

    @Test
    fun `copy args are generated first, then global, then job args`() {
        val args = RcloneArgs.copyArgs(
            localSource = "/data/user/0/app/cache/root_stage/custom.maildir",
            remoteDest = "nas:safe/phone/rodrigomotog8power/services/mailbackup/Maildir",
            configPath = "/data/user/0/app/cache/rclone.conf",
            cacheDir = "/data/local/tmp/uback-rclone",
            globalArgs = listOf("--transfers", "16"),
            jobArgs = listOf("--max-age", "2d"),
        )
        assertEquals("copy", args[0])
        assertEquals("/data/user/0/app/cache/root_stage/custom.maildir", args[1])
        assertEquals("nas:safe/phone/rodrigomotog8power/services/mailbackup/Maildir", args[2])
        assertTrue(args.contains("--use-json-log"))
        val transfers = args.indexOf("--transfers")
        val maxAge = args.indexOf("--max-age")
        val config = args.indexOf("--config")
        assertTrue(config in 0 until transfers)
        assertTrue(transfers < maxAge)
        assertEquals("16", args[transfers + 1])
        assertEquals("2d", args[maxAge + 1])
    }

    @Test
    fun `check args verify one-way and drop immutable`() {
        val args = RcloneArgs.checkArgs(
            localSource = "/src",
            remoteDest = "nas:dest",
            configPath = "/cfg",
            cacheDir = "/cache",
            globalArgs = listOf("--immutable", "--transfers", "8"),
        )
        assertEquals("check", args[0])
        assertTrue(args.contains("--one-way"))
        assertFalse(args.contains("--immutable"))
        assertTrue(args.contains("--transfers"))
    }
}
