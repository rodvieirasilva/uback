package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationStoreTest {

    private val destinations = listOf(
        DestinationSettings(
            id = "nas",
            name = "NAS",
            host = "10.0.0.2",
            share = "backup",
            username = "user",
            password = "first-secret",
        ),
        DestinationSettings(
            id = "s3",
            name = "Cloud",
            enabled = false,
            type = "s3",
            host = "https://s3.example.com",
            share = "bucket",
            password = "second-secret",
        ),
    )

    @Test
    fun `public list round-trips without passwords`() {
        val raw = DestinationStore.encode(destinations)
        assertFalse(raw.contains("first-secret"))
        assertFalse(raw.contains("second-secret"))
        assertEquals(
            destinations.map { it.copy(password = "") },
            DestinationStore.decode(raw),
        )
    }

    @Test
    fun `decode tolerates junk and old data`() {
        assertTrue(DestinationStore.decode(null).isEmpty())
        assertTrue(DestinationStore.decode("").isEmpty())
        assertTrue(DestinationStore.decode("not json").isEmpty())
        val legacy = """[{"host":"nas","share":"backup"}]"""
        assertEquals("primary", DestinationStore.decode(legacy).single().id)
    }

    @Test
    fun `new ids stay unique`() {
        val first = DestinationStore.nextId(emptyList(), "My NAS")
        assertEquals("my-nas", first)
        val existing = listOf(DestinationSettings(id = first))
        assertEquals("my-nas-2", DestinationStore.nextId(existing, "My NAS"))
        assertEquals("destination", DestinationStore.nextId(emptyList(), "!!!"))
    }
}
