package uback.rodvieirasilva.github.io.settings

import android.content.Context
import org.json.JSONObject

/**
 * Compile-time defaults baked into the APK as `assets/uback-defaults.json`
 * (generated from `config.toml` / `configs/` by `scripts/parse_config.py`).
 *
 * The asset is gitignored: it can contain credentials exactly like the old
 * `dart_defines.json` did.
 */
object BuildDefaults {
    fun load(context: Context): Map<String, String> {
        val text = runCatching {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyMap()
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        val out = mutableMapOf<String, String>()
        json.keys().forEach { key -> out[key] = json.optString(key) }
        return out
    }

    const val ASSET = "uback-defaults.json"
}
