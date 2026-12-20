package uback.rodvieirasilva.github.io.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteFormatterTest {

    @Test
    fun `date and unknown formatters keep the default layout`() {
        assertNull(RemoteFormatter.resolve("", "", "camera", "", "20261220_101500"))
        assertNull(RemoteFormatter.resolve("date", "", "camera", "2023/01", "20261220_101500"))
        assertNull(RemoteFormatter.resolve("nope", "", "camera", "", "stamp"))
    }

    @Test
    fun `flat ignores the relative dir`() {
        assertEquals(
            "custom/dji",
            RemoteFormatter.resolve("flat", "", "custom/dji/", "sub/dir", "stamp"),
        )
    }

    @Test
    fun `mirror keeps the source tree`() {
        assertEquals(
            "services/mail/2026/12",
            RemoteFormatter.resolve("mirror", "", "services/mail", "2026/12", "stamp"),
        )
        assertEquals(
            "services/mail",
            RemoteFormatter.resolve("mirror", "", "services/mail", "", "stamp"),
        )
    }

    @Test
    fun `snapshot prefixes the run stamp`() {
        assertEquals(
            "services/mail/20261220_101500/2026/12",
            RemoteFormatter.resolve("snapshot", "", "services/mail", "2026/12", "20261220_101500"),
        )
    }

    @Test
    fun `template replaces tokens and normalizes separators`() {
        assertEquals(
            ".uback/config/uback-config.json",
            RemoteFormatter.resolve(
                "template",
                "{destination}/{name}",
                ".uback/config",
                "",
                "stamp",
                mapOf("name" to "uback-config.json"),
            ),
        )
        assertEquals(
            "camera/2023/01/IMG_1.jpg",
            RemoteFormatter.format(
                "{destination}/{yyyy}/{MM}/{name}",
                mapOf(
                    "destination" to "camera",
                    "yyyy" to "2023",
                    "MM" to "01",
                    "name" to "IMG_1.jpg",
                ),
            ),
        )
        // Path traversal segments are dropped.
        assertEquals("safe/file", RemoteFormatter.format("{a}/file", mapOf("a" to "../safe")))
    }

    @Test
    fun `every advertised type is handled`() {
        for (type in RemoteFormatter.types) {
            val result = RemoteFormatter.resolve(
                type,
                "{destination}/{name}",
                "dest",
                "rel",
                "stamp",
                mapOf("name" to "f"),
            )
            if (type == RemoteFormatter.DATE) assertNull(result) else assertEquals(type, true, result != null)
        }
    }
}
