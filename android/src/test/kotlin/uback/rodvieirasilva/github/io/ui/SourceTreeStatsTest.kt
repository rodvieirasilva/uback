package uback.rodvieirasilva.github.io.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceTreeStatsTest {

    private val stats = mapOf(
        "camera.raw" to mapOf("count" to 2, "totalBytes" to 100L),
        "camera.images" to mapOf("count" to 1, "totalBytes" to 50),
        "empty" to mapOf("count" to "not a number"),
    )

    @Test
    fun `leaf counters read numbers defensively`() {
        assertEquals(2L, countOf(stats, "camera.raw"))
        assertEquals(100L, bytesOf(stats, "camera.raw"))
        // Int values are widened, non-numbers and missing ids are zero.
        assertEquals(50L, bytesOf(stats, "camera.images"))
        assertEquals(0L, countOf(stats, "empty"))
        assertEquals(0L, countOf(stats, "missing"))
        assertEquals(0L, bytesOf(stats, "missing"))
    }

    @Test
    fun `group counters sum every leaf`() {
        val leaves = setOf("camera.raw", "camera.images", "missing")
        assertEquals(3L, countOf(stats, leaves))
        assertEquals(150L, bytesOf(stats, leaves))
    }

    @Test
    fun `empty groups count as zero`() {
        assertEquals(0L, countOf(stats, emptySet()))
        assertEquals(0L, bytesOf(stats, emptySet()))
    }
}
