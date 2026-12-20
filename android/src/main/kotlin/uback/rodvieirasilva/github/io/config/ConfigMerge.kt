package uback.rodvieirasilva.github.io.config

/**
 * Merges layered config documents: tables merge by key, scalars are replaced,
 * lists are replaced except lists of tables carrying a string `id` (providers,
 * exporters), which merge entry by entry by that id.
 */
object ConfigMerge {

    fun merge(base: Map<String, Any?>, override: Map<String, Any?>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>(base)
        for ((key, value) in override) {
            val existing = out[key]
            out[key] = when {
                existing is Map<*, *> && value is Map<*, *> ->
                    merge(existing.toStringKeyed(), value.toStringKeyed())

                existing is List<*> && value is List<*> &&
                    isIdTable(existing) && isIdTable(value) -> mergeIdLists(existing, value)

                else -> value
            }
        }
        return out
    }

    private fun isIdTable(list: List<*>): Boolean =
        list.isNotEmpty() && list.all { it is Map<*, *> && it["id"] is String }

    private fun mergeIdLists(base: List<*>, override: List<*>): List<Any?> {
        val merged = base.toMutableList()
        for (entry in override) {
            val id = (entry as Map<*, *>)["id"]
            val index = merged.indexOfFirst { (it as Map<*, *>)["id"] == id }
            if (index < 0) {
                merged.add(entry)
            } else {
                val existing = merged[index]
                merged[index] = if (existing is Map<*, *> && entry is Map<*, *>) {
                    merge(existing.toStringKeyed(), entry.toStringKeyed())
                } else {
                    entry
                }
            }
        }
        return merged
    }
}

internal fun Map<*, *>.toStringKeyed(): Map<String, Any?> =
    entries.associate { it.key.toString() to it.value }
