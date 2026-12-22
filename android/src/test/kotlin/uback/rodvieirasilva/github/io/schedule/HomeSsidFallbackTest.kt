package uback.rodvieirasilva.github.io.schedule

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSsidFallbackTest {

    @Test
    fun `an explicitly saved ssid wins over the build default`() {
        assertEquals("Home", resolveHomeSsid("Home", "Build"))
        assertEquals("Home", resolveHomeSsid("  Home  ", "Build"))
    }

    @Test
    fun `a blank saved ssid falls back to the build default`() {
        assertEquals("Build", resolveHomeSsid(null, "Build"))
        assertEquals("Build", resolveHomeSsid("", "Build"))
        assertEquals("Build", resolveHomeSsid("   ", "Build"))
    }

    @Test
    fun `a blank build default stays blank`() {
        assertEquals("", resolveHomeSsid(null, ""))
        assertEquals("", resolveHomeSsid("  ", ""))
    }
}
