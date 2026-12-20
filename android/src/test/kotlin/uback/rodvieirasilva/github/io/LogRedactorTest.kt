package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Test

class LogRedactorTest {

    @Test
    fun `masks key value assignments`() {
        assertEquals(
            "password=<redacted>",
            LogRedactor.redact("password=hunter2"),
        )
        assertEquals(
            "api_hash: <redacted> done",
            LogRedactor.redact("api_hash: abc123 done"),
        )
        assertEquals(
            "Backup key = <redacted>",
            LogRedactor.redact("Backup key = \"0123456789abcdef\""),
        )
    }

    @Test
    fun `masks smb uri credentials`() {
        assertEquals(
            "smb://user:<redacted>@nas/share",
            LogRedactor.redact("smb://user:s3cret@nas/share"),
        )
    }

    @Test
    fun `masks long hex runs`() {
        val key = "0123456789abcdef".repeat(4)
        assertEquals(
            "key <redacted> stored",
            LogRedactor.redact("key $key stored"),
        )
    }

    @Test
    fun `keeps ordinary messages intact`() {
        val message = "Uploading IMG_2023.jpg -> camera/2023/01 (12469 bytes, single-pass=true)"
        assertEquals(message, LogRedactor.redact(message))
    }
}
