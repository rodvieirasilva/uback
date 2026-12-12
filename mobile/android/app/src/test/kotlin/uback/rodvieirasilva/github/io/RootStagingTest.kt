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
}
