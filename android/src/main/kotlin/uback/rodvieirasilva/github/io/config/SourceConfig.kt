package uback.rodvieirasilva.github.io.config

/**
 * Typed view over the merged `[sources]` configuration:
 *
 * - `providers`: the source tree nodes (id, type, parent, paths, ...).
 * - `defaults`: per-type settings (`whatsapp_key`/`whatsapp_key_env`, Telegram
 *   credentials, ...), declared as `[[sources.defaults]] type = "..."` or
 *   `[sources.defaults.<type>]`.
 */
class SourceConfig(val merged: Map<String, Any?>) {
    val sources: Map<String, Any?> = (merged["sources"] as? Map<*, *>)?.toStringKeyed() ?: emptyMap()

    val providers: List<Map<String, Any?>> = sources.listOfMaps("providers")
    val defaults: Map<String, Map<String, Any?>> = sources.defaultsByType()

    fun chatDefault(type: String): Map<String, Any?> = defaults[type.lowercase()] ?: emptyMap()

    fun whatsappKeyEnv(): String = (chatDefault("whatsapp")["whatsapp_key_env"] as? String)?.trim() ?: ""

    fun whatsappKey(): String? =
        (chatDefault("whatsapp")["whatsapp_key"] as? String)?.trim()?.takeIf { it.isNotEmpty() }

    /** Ids declared by `[[sources.providers]]` (empty when none). */
    fun declaredIds(): Set<String> = providers
        .mapNotNull { (it["id"] as? String)?.trim()?.takeIf(String::isNotEmpty) }
        .toSet()

    companion object {
        val empty = SourceConfig(emptyMap())
    }
}

private fun Map<String, Any?>.listOfMaps(key: String): List<Map<String, Any?>> =
    (this[key] as? List<*>)
        ?.mapNotNull { entry -> (entry as? Map<*, *>)?.toStringKeyed() }
        ?: emptyList()

private fun Map<String, Any?>.defaultsByType(): Map<String, Map<String, Any?>> {
    val out = LinkedHashMap<String, Map<String, Any?>>()
    val entries = when (val raw = this["defaults"]) {
        is List<*> -> raw.mapNotNull { (it as? Map<*, *>)?.toStringKeyed() }
        is Map<*, *> -> raw.toStringKeyed().map { (type, value) ->
            ((value as? Map<*, *>)?.toStringKeyed() ?: emptyMap()) + ("type" to type)
        }
        else -> emptyList()
    }
    for (entry in entries) {
        val type = (entry["type"] as? String)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: continue
        out[type] = out[type].orEmpty() + entry
    }
    return out
}
