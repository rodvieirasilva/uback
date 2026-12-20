package uback.rodvieirasilva.github.io.config

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Loads the local motog8power profile through the same pipeline the app uses.
 *
 * The profile files are gitignored (they hold credentials), so the tests skip
 * silently when they are absent - CI stays green - and never print or assert on
 * secret values. Run them on the machine that owns the configs.
 */
class ConfigProfilesTest {

    private val root: File
        get() = generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "mise.toml").isFile }
            ?: File("")

    @Test
    fun `the layered motog8power profile merges and builds sources`() {
        val profileDir = File(root, "configs/rodrigomotog8power")
        val baseDir = File(root, "configs/base")
        assumeTrue(
            "private layered configs not present",
            profileDir.isDirectory && baseDir.isDirectory,
        )

        val base = SourceConfigFiles(baseDir).load()
        val profile = SourceConfigFiles(profileDir).load()
        assertProfile(ConfigMerge.merge(base.merged, profile.merged))
    }

    @Test
    fun `the flat motog8power config parses`() {
        val file = File(root, "config.rodrigomotog8power.local.toml")
        assumeTrue("private flat config not present", file.isFile)

        assertProfile(Toml.parse(file.readText()))
    }

    /** Structural checks only: never a value from the config. */
    private fun assertProfile(merged: Map<String, Any?>) {
        val sources = (merged["sources"] as? Map<*, *>)?.toStringKeyed() ?: emptyMap()
        val entries = sourceEntries(sources)
        assertFalse("the profile must declare sources", entries.isEmpty())
        assertTrue(entries.any { !(it["id"] as? String).isNullOrBlank() })
        assertTrue(
            "declared ids are never blank",
            entries.mapNotNull { it["id"] as? String }.all { it.isNotBlank() },
        )
        assertTrue(
            "the profile must declare source groups",
            (sources["groups"] as? Map<*, *>)?.isNotEmpty() == true,
        )

        val destinations = destinationsOf(merged)
        assertTrue("the profile must declare destinations", destinations.isNotEmpty())
        for (dest in destinations) {
            assertTrue("destination host missing", dest["host"].toString().isNotBlank())
            assertTrue("destination share missing", dest["share"].toString().isNotBlank())
        }
    }

    /** Both schema generations: legacy `exporters` and the new `providers`. */
    private fun sourceEntries(sources: Map<String, Any?>): List<Map<String, Any?>> =
        listOf("exporters", "providers").flatMap { key ->
            (sources[key] as? List<*>)
                ?.mapNotNull { (it as? Map<*, *>)?.toStringKeyed() }
                ?: emptyList()
        }

    /** `[[destinations]]` as string-keyed maps (empty when the legacy form is used). */
    private fun destinationsOf(map: Map<String, Any?>): List<Map<String, Any?>> =
        (map["destinations"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.toStringKeyed() }
            ?: emptyList()
}
