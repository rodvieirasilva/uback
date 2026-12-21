package uback.rodvieirasilva.github.io.settings

import uback.rodvieirasilva.github.io.SourceCatalog

/** The full persisted session: destinations, source selection and run options. */
data class AppState(
    /** Every configured destination, in run order. Never empty. */
    val destinations: List<DestinationSettings> = listOf(DestinationSettings()),
    val whatsappKey: String = "",
    val enabledSources: Set<String> = SourceCatalog.enabledByDefaultIds,
    val mode: String = "copy",
    val limitType: String = "all",
    val limitValue: Int = 200,
    val deviceFolder: String = "",
    val customFolders: List<CustomFolderEntry> = emptyList(),
    val savedSelections: List<SavedSelection> = emptyList(),
    /** Snapshots kept per source family, applied to every enabled destination. */
    val retention: Map<String, Int> = RetentionSettings.defaults,
    /**
     * Expanded tree node ids, persisted with the session. `null` means "never
     * customised": the UI then expands the top-level groups.
     */
    val expandedSources: Set<String>? = null,
) {
    /** First enabled destination (or the first one): the primary for schedules. */
    val destination: DestinationSettings
        get() = destinations.firstOrNull { it.enabled }
            ?: destinations.firstOrNull()
            ?: DestinationSettings()

    /** Enabled and fully configured destinations, in list order. */
    val enabledDestinations: List<DestinationSettings>
        get() = destinations.filter { it.enabled && it.isConfigured() }
}
