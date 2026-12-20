package uback.rodvieirasilva.github.io

/**
 * The built-in source catalog model and its derived views.
 *
 * The actual source entries are data in [BuiltInSources]: every source owns its
 * display name, classifier prefixes, media kinds and device folders, so there is
 * no separate mapping or scan-root list to keep in sync.
 *
 * See docs/SOURCES.md for the target model (providers, types, defaults).
 */
object SourceCatalog {

    /** What may happen to the local file after a verified transfer. */
    enum class DeletePolicy {
        /** Delete only after the remote SHA-256 read-back passed (the gate). */
        VERIFIED,

        /** Never delete: chat databases and other read-only sources. */
        NEVER,

        /** Generated or staged copies: delete once the run is verified. */
        TEMP,
    }

    /** How a source produces its files. */
    enum class Exporter {
        FILES,
        SNAPSHOT,
        WHATSAPP_DELTA,
        TELEGRAM_DELTA,
    }

    /** Ordered folder-prefix rule: most specific first. */
    data class Rule(
        val prefixes: List<String>,
        val mediaKinds: Set<String>,
        val sourceId: String,
        val remoteSubpath: String,
    )

    /** One backup source. Everything about it is data, owned by this entry. */
    data class SourceSpec(
        val id: String,
        val remoteSubpath: String,
        val displayName: String,
        val prefixes: List<String> = emptyList(),
        val mediaKinds: Set<String> = emptySet(),
        val deletePolicy: DeletePolicy = DeletePolicy.VERIFIED,
        val exporter: Exporter = Exporter.FILES,
        val enabledByDefault: Boolean = false,
        /** Device folders walked directly (may hold `.nomedia` files). */
        val scanRoots: List<String> = emptyList(),
    )

    /** A visual-only node: it has no files, only a name in the tree. */
    data class SourceGroup(val id: String, val displayName: String)

    /**
     * A chat app family. [pathMarkers] decide which app a file belongs to;
     * the first matching app wins (Business before WhatsApp, as its path
     * contains "whatsapp" too).
     */
    data class ChatApp(
        val idPrefix: String,
        val remotePrefix: String,
        val pathMarkers: List<String>,
    )

    /** Folder marker -> leaf suffix, optionally requiring a media kind. */
    data class ChatMediaRule(
        val markers: List<String>,
        val requiredKind: String?,
        val idSuffix: String,
    )

    /** Telegram: folder marker or media kind maps to a leaf suffix, in priority order. */
    data class TelegramRule(
        val markers: List<String>,
        val mediaKind: String,
        val idSuffix: String,
    )

    val chatApps: List<ChatApp> = listOf(
        ChatApp("whatsapp_business", "whatsapp-business", listOf("whatsapp business", "com.whatsapp.w4b")),
        ChatApp("whatsapp", "whatsapp", listOf("whatsapp")),
    )

    val chatMediaRules: List<ChatMediaRule> = listOf(
        ChatMediaRule(listOf("voice notes"), "audio", "audios"),
        ChatMediaRule(listOf("images"), "image", "images"),
        ChatMediaRule(listOf("video"), "video", "videos"),
        ChatMediaRule(listOf("audio"), "audio", "audios"),
        ChatMediaRule(listOf("documents"), null, "documents"),
    )

    val telegramRules: List<TelegramRule> = listOf(
        TelegramRule(listOf("telegram documents"), "document", "documents"),
        TelegramRule(listOf("telegram audio"), "audio", "audios"),
        TelegramRule(listOf("telegram video"), "video", "videos"),
        TelegramRule(listOf("telegram images"), "image", "images"),
    )

    /** Files that match no Telegram rule are treated as documents. */
    const val TELEGRAM_FALLBACK_SUFFIX: String = "documents"

    val sources: List<SourceSpec> = BuiltInSources.sources
    val groups: List<SourceGroup> = BuiltInSources.groups

    private val specsById: Map<String, SourceSpec> = sources.associateBy { it.id }
    private val groupsById: Map<String, SourceGroup> = groups.associateBy { it.id }

    val fileIds: Set<String> = idsWhere { it.exporter == Exporter.FILES }
    val snapshotIds: Set<String> = idsWhere { it.exporter == Exporter.SNAPSHOT }
    val deltaIds: Set<String> = idsWhere {
        it.exporter == Exporter.WHATSAPP_DELTA || it.exporter == Exporter.TELEGRAM_DELTA
    }
    val readOnlyIds: Set<String> = idsWhere { it.deletePolicy == DeletePolicy.NEVER }
    val enabledByDefaultIds: Set<String> = idsWhere { it.enabledByDefault }

    /** Folder rules, most specific first (declaration order is preserved). */
    val rules: List<Rule> = sources
        .filter { it.prefixes.isNotEmpty() }
        .map { Rule(it.prefixes, it.mediaKinds, it.id, it.remoteSubpath) }

    /** Every directly-walked folder, owned by its source. */
    val scanRootPaths: List<String> = sources.flatMap { it.scanRoots }

    fun byId(id: String): SourceSpec? = specsById[id]

    fun groupLabel(id: String): String? = groupsById[id]?.displayName

    /** Leaf name, else group name, else the last id segment. */
    fun displayName(id: String): String =
        specsById[id]?.displayName
            ?: groupLabel(id)
            ?: id.substringAfterLast('.').replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun deletePolicy(id: String): DeletePolicy =
        specsById[id]?.deletePolicy ?: DeletePolicy.VERIFIED

    private fun idsWhere(predicate: (SourceSpec) -> Boolean): Set<String> =
        sources.filter(predicate).map { it.id }.toSet()
}
