package uback.rodvieirasilva.github.io.config

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Reads the on-device `config.d/` directory (`*.toml` / `*.json`, lexical order). */
class SourceConfigFiles(private val dir: File) {

    data class Loaded(val merged: Map<String, Any?>, val warnings: List<String>)

    fun load(): Loaded {
        val warnings = mutableListOf<String>()
        if (!dir.isDirectory) return Loaded(emptyMap(), warnings)

        val files = dir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in SUFFIXES }
            ?.sortedBy { it.name }
            ?: emptyList()

        var merged: Map<String, Any?> = emptyMap()
        val stems = mutableSetOf<String>()
        for (file in files) {
            if (!stems.add(file.nameWithoutExtension)) {
                warnings += "${file.name}: duplicate config '${file.nameWithoutExtension}', skipped"
                continue
            }
            val parsed = runCatching {
                val text = file.readText()
                if (file.extension.equals("json", ignoreCase = true)) {
                    jsonToMap(JSONObject(text))
                } else {
                    Toml.parse(text)
                }
            }.getOrElse { error ->
                warnings += "${file.name}: skipped (${error.message})"
                null
            } ?: continue
            val versionError = ConfigSchema.check(parsed)
            if (versionError != null) {
                warnings += "${file.name}: skipped ($versionError)"
                continue
            }
            merged = ConfigMerge.merge(merged, parsed)
        }
        return Loaded(merged, warnings)
    }

    companion object {
        private val SUFFIXES = setOf("toml", "json")

        fun jsonToMap(obj: JSONObject): Map<String, Any?> =
            obj.keys().asSequence().associate { key -> key to jsonValue(obj.get(key)) }

        private fun jsonValue(value: Any?): Any? = when (value) {
            is JSONObject -> jsonToMap(value)
            is JSONArray -> (0 until value.length()).map { jsonValue(value.get(it)) }
            else -> value
        }
    }
}
