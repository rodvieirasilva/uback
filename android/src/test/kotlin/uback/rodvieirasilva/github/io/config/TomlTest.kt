package uback.rodvieirasilva.github.io.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TomlTest {

    @Test
    fun `scalars, comments and escapes`() {
        val parsed = Toml.parse(
            """
            # comment
            name = "UBack"   # trailing comment
            hash = "a#b"
            literal = 'raw \n'
            count = 42
            ratio = 0.5
            enabled = true
            disabled = false
            """.trimIndent(),
        )
        assertEquals("UBack", parsed["name"])
        assertEquals("a#b", parsed["hash"])
        assertEquals("raw \\n", parsed["literal"])
        assertEquals(42L, parsed["count"])
        assertEquals(0.5, parsed["ratio"])
        assertEquals(true, parsed["enabled"])
        assertEquals(false, parsed["disabled"])
    }

    @Test
    fun `tables, dotted keys and arrays of tables`() {
        val parsed = Toml.parse(
            """
            [destination]
            type = "smb_nas"

            [device]
            folder = "phone"

            [destinations.smb]
            host = "nas"
            port = 445

            [[sources.providers]]
            id = "camera.images"
            paths = ["DCIM/Camera"]

            [[sources.providers]]
            id = "dji"
            parent = "camera"
            """.trimIndent(),
        )
        assertEquals("smb_nas", (parsed["destination"] as Map<*, *>)["type"])
        assertEquals("phone", (parsed["device"] as Map<*, *>)["folder"])
        assertEquals("nas", ((parsed["destinations"] as Map<*, *>)["smb"] as Map<*, *>)["host"])
        val providers = (parsed["sources"] as Map<*, *>)["providers"] as List<*>
        assertEquals(2, providers.size)
        assertEquals("camera.images", (providers[0] as Map<*, *>)["id"])
        assertEquals("camera", (providers[1] as Map<*, *>)["parent"])
    }

    @Test
    fun `multi-line arrays and inline tables`() {
        val parsed = Toml.parse(
            """
            args = [
              "--transfers", "16",
              "--max-age", "2d",
            ]

            jobs = [
              { id = "daily", days = [1, 2, 3], hour = 23, minute = 30, engine = "rclone" },
              { id = "weekly", days = [7] },
            ]
            """.trimIndent(),
        )
        assertEquals(listOf("--transfers", "16", "--max-age", "2d"), parsed["args"])
        val jobs = parsed["jobs"] as List<*>
        assertEquals(2, jobs.size)
        val daily = jobs[0] as Map<*, *>
        assertEquals("daily", daily["id"])
        assertEquals(listOf(1L, 2L, 3L), daily["days"])
        assertEquals("rclone", daily["engine"])
    }

    @Test
    fun `re-opening a table merges into it`() {
        val parsed = Toml.parse(
            """
            [sources]
            mode = "extend"

            [sources.defaults.whatsapp]
            whatsapp_key_env = "WHATSAPP_64DIGI_x"
            """.trimIndent(),
        )
        val sources = parsed["sources"] as Map<*, *>
        assertEquals("extend", sources["mode"])
        assertEquals(
            "WHATSAPP_64DIGI_x",
            ((sources["defaults"] as Map<*, *>)["whatsapp"] as Map<*, *>)["whatsapp_key_env"],
        )
    }

    @Test
    fun `parse errors mention the line`() {
        val broken = listOf(
            "key = \"unterminated",
            "key = [1, 2",
            "not a key value",
            "key = nope",
        )
        for (input in broken) {
            val error = runCatching { Toml.parse(input) }.exceptionOrNull()
            assertTrue("expected a failure for: $input", error is IllegalStateException || error is IllegalArgumentException)
            assertTrue("expected the line in: ${error?.message}", error?.message?.contains("line 1") == true)
        }
    }
}
