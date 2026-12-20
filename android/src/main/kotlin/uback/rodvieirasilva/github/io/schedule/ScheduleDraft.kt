package uback.rodvieirasilva.github.io.schedule

import uback.rodvieirasilva.github.io.backup.BackupLimit
import uback.rodvieirasilva.github.io.settings.AppState

/**
 * Maps the runtime settings onto a [ScheduleConfig]. Pure so the mapping is
 * unit tested without WorkManager.
 */
object ScheduleDraft {
    /**
     * Builds the sealed config from the app settings. [base] carries the fields
     * this screen does not edit (rclone engine, timeouts) so saving never wipes
     * them; [gates] are the global automation switches.
     */
    fun build(
        state: AppState,
        enabled: Boolean,
        schedules: List<ScheduleEntry>,
        deviceFolder: String,
        gates: AutomationGates = AutomationGates(),
        base: ScheduleConfig = ScheduleConfig(),
    ): ScheduleConfig {
        val dest = state.destination
        val normalized = gates.normalized()
        return base.copy(
            enabled = enabled,
            schedules = resolve(state, schedules),
            enabledSourceIds = state.enabledSources,
            mode = state.mode,
            // 0 = unlimited, matching the per-window override semantics.
            batchLimit = if (state.limitType == BackupLimit.TYPE_FILES) state.limitValue else 0,
            destinationType = dest.type,
            host = dest.host,
            port = dest.port,
            share = dest.share,
            basePath = dest.basePath,
            domain = dest.domain,
            username = dest.username,
            password = dest.password,
            whatsappKey = state.whatsappKey.takeIf { it.isNotBlank() },
            deviceFolder = deviceFolder,
            customFolders = state.customFolders.map { it.toSpec() },
            retention = state.retention,
            wifiOnly = normalized.wifiOnly,
            chargingOnly = normalized.chargingOnly,
            homeSsid = normalized.homeSsid.takeIf { it.isNotBlank() },
            batteryFloorPercent = normalized.batteryFloorPercent,
            galleryAutoSync = normalized.galleryAutoSync,
        )
    }

    /**
     * Binds every window to its saved selection (falling back to the current
     * selection), clamps time fields and keeps at least one weekday.
     */
    fun resolve(state: AppState, schedules: List<ScheduleEntry>): List<ScheduleEntry> {
        val selections = state.savedSelections.associateBy { it.id }
        return schedules.ifEmpty { listOf(ScheduleEntry(id = "daily")) }.map { entry ->
            val selection = selections[entry.selectionId]
            entry.copy(
                id = entry.id.ifBlank { "s1" },
                days = entry.days.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() },
                hour = entry.hour.coerceIn(0, 23),
                minute = entry.minute.coerceIn(0, 59),
                sourceIds = selection?.sourceIds
                    ?: entry.sourceIds.ifEmpty { state.enabledSources },
            )
        }
    }

    /** Next free `sN` id for a new window. */
    fun nextId(schedules: List<ScheduleEntry>): String {
        val highest = schedules.maxOfOrNull { entry ->
            Regex("(\\d+)$").find(entry.id)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        } ?: 0
        return "s${highest + 1}"
    }
}
