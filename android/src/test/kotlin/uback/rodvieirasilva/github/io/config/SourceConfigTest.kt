package uback.rodvieirasilva.github.io.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SourceConfigTest {

    @get:Rule
    val temp = TemporaryFolder()

    // ----------------------------------------------------------- ConfigMerge

    @Test
    fun `tables merge, scalars and lists are replaced`() {
        val merged = ConfigMerge.merge(
            mapOf(
                "sources" to mapOf("mode" to "extend", "list" to listOf(1, 2)),
                "keep" to true,
            ),
            mapOf(
                "sources" to mapOf("mode" to "replace", "list" to listOf(3)),
            ),
        )
        val sources = merged["sources"] as Map<*, *>
        assertEquals("replace", sources["mode"])
        assertEquals(listOf(3), sources["list"])
        assertEquals(true, merged["keep"])
    }

    @Test
    fun `id tables merge by id and append new entries`() {
        val merged = ConfigMerge.merge(
            mapOf("providers" to listOf(mapOf("id" to "a", "name" to "A", "paths" to listOf("x")))),
            mapOf(
                "providers" to listOf(
                    mapOf("id" to "a", "name" to "A2", "paths" to listOf("y")),
                    mapOf("id" to "b", "name" to "B"),
                ),
            ),
        )
        val providers = merged["providers"] as List<*>
        assertEquals(2, providers.size)
        assertEquals("A2", (providers[0] as Map<*, *>)["name"])
        assertEquals(listOf("y"), (providers[0] as Map<*, *>)["paths"])
        assertEquals("B", (providers[1] as Map<*, *>)["name"])
    }

    @Test
    fun `merge does not mutate the base`() {
        val base = mapOf("sources" to mapOf("mode" to "extend"))
        ConfigMerge.merge(base, mapOf("sources" to mapOf("mode" to "replace")))
        assertEquals("extend", (base["sources"] as Map<*, *>)["mode"])
    }

    // ---------------------------------------------------------- SourceConfig

    private fun config(): SourceConfig = SourceConfig(
        mapOf(
            "sources" to mapOf(
                "providers" to listOf(
                    mapOf("id" to "camera.images", "type" to "media"),
                    mapOf("id" to "dji", "type" to "folder", "parent" to "camera"),
                    mapOf("id" to ""),
                ),
                "defaults" to listOf(
                    mapOf("type" to "WhatsApp", "whatsapp_key_env" to "WHATSAPP_64DIGI_x"),
                    mapOf("type" to "telegram", "api_id" to 123, "api_hash" to "h"),
                ),
            ),
        ),
    )

    @Test
    fun `providers and declared ids`() {
        val config = config()
        assertEquals(3, config.providers.size)
        assertEquals(setOf("camera.images", "dji"), config.declaredIds())
    }

    @Test
    fun `defaults are keyed by lower-case type`() {
        val config = config()
        assertEquals("WHATSAPP_64DIGI_x", config.whatsappKeyEnv())
        assertEquals(null, config.whatsappKey())
        assertEquals(123, config.chatDefault("telegram")["api_id"])
        assertEquals("h", config.chatDefault("telegram")["api_hash"])
        assertTrue(config.chatDefault("missing").isEmpty())
    }

    @Test
    fun `defaults also parse the table form`() {
        val config = SourceConfig(
            mapOf("sources" to mapOf("defaults" to mapOf("whatsapp" to mapOf("whatsapp_key" to "abc")))),
        )
        assertEquals("abc", config.whatsappKey())
    }

    // ------------------------------------------------------ SourceConfigFiles

    @Test
    fun `files merge in lexical order`() {
        val dir = temp.newFolder("config.d")
        File(dir, "10-base.toml").writeText("[sources]\nmode = \"extend\"\n")
        File(dir, "20-device.json").writeText("""{"sources": {"mode": "replace", "providers": [{"id": "a"}]}}""")

        val loaded = SourceConfigFiles(dir).load()
        assertTrue(loaded.warnings.isEmpty())
        val sources = loaded.merged["sources"] as Map<*, *>
        assertEquals("replace", sources["mode"])
        assertEquals(1, (sources["providers"] as List<*>).size)
    }

    @Test
    fun `a broken file is skipped with a warning`() {
        val dir = temp.newFolder("config.d")
        File(dir, "10-good.toml").writeText("[sources]\nmode = \"extend\"\n")
        File(dir, "20-broken.toml").writeText("this is not toml")

        val loaded = SourceConfigFiles(dir).load()
        assertEquals(1, loaded.warnings.size)
        assertTrue(loaded.warnings.single().contains("20-broken.toml"))
        assertTrue((loaded.merged["sources"] as Map<*, *>).containsKey("mode"))
    }

    @Test
    fun `duplicate stems and unknown extensions`() {
        val dir = temp.newFolder("config.d")
        File(dir, "10-base.json").writeText("""{"sources": {"mode": "replace"}}""")
        File(dir, "10-base.toml").writeText("[sources]\nmode = \"extend\"\n")
        File(dir, "notes.txt").writeText("ignored")

        val loaded = SourceConfigFiles(dir).load()
        assertEquals("replace", (loaded.merged["sources"] as Map<*, *>)["mode"])
        assertEquals(1, loaded.warnings.size)
    }

    @Test
    fun `a file for a newer schema is skipped`() {
        val dir = temp.newFolder("config.d")
        File(dir, "10-base.toml").writeText("schema_version = 1\n[sources]\nmode = \"extend\"\n")
        File(dir, "20-future.toml").writeText("schema_version = 2\n[sources]\nmode = \"replace\"\n")

        val loaded = SourceConfigFiles(dir).load()
        assertEquals("extend", (loaded.merged["sources"] as Map<*, *>)["mode"])
        assertEquals(1, loaded.warnings.size)
        assertTrue(loaded.warnings.single().contains("newer than this UBack"))
    }

    @Test
    fun `missing directory is empty`() {
        val loaded = SourceConfigFiles(File(temp.root, "nope")).load()
        assertTrue(loaded.merged.isEmpty())
        assertFalse(loaded.warnings.isNotEmpty())
    }
}
