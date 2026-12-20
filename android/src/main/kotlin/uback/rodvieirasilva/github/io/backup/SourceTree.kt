package uback.rodvieirasilva.github.io.backup

import uback.rodvieirasilva.github.io.SourceCatalog

/** A node of the source tree shown in the UI. Leaves are backup sources. */
data class SourceNode(
    val id: String,
    val label: String,
    val children: List<SourceNode> = emptyList(),
) {
    val isLeaf: Boolean get() = children.isEmpty()

    val leafIds: Set<String>
        get() = if (isLeaf) setOf(id) else children.flatMapTo(mutableSetOf()) { it.leafIds }
}

/** Builds the hierarchical tree from the flat [SourceCatalog] ids. */
object SourceTreeBuilder {
    fun build(specs: List<SourceCatalog.SourceSpec> = SourceCatalog.sources): List<SourceNode> {
        val root = LinkedHashMap<String, MutableNode>()
        for (spec in specs) {
            var level = root
            var path = ""
            val parts = spec.id.split('.')
            parts.forEachIndexed { index, part ->
                path = if (path.isEmpty()) part else "$path.$part"
                val node = level.getOrPut(part) { MutableNode(path) }
                level = node.children
            }
        }
        return root.values.map { it.toNode() }
    }

    private class MutableNode(val id: String) {
        val children = LinkedHashMap<String, MutableNode>()

        fun toNode(): SourceNode = SourceNode(
            id = id,
            label = SourceCatalog.displayName(id),
            children = children.values.map { it.toNode() },
        )
    }
}
