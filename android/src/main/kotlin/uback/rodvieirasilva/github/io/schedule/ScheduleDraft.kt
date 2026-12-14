package uback.rodvieirasilva.github.io.schedule

import uback.rodvieirasilva.github.io.backup.BackupLimit
import uback.rodvieirasilva.github.io.settings.AppState

/**
 * Maps the runtime settings onto a [ScheduleConfig]. Pure so the mapping is
 * unit tested without WorkManager.
 */
object ScheduleDraft {
    fun build(
        state: AppState,
        enabled: Boolean,
        hour: Int,
        minute: Int,
        deviceFolder: String,
    ): ScheduleConfig {
        val dest = state.destination
        return ScheduleConfig(
            enabled = enabled,
            schedules = listOf(
                ScheduleEntry(
                    id = "daily",
                    days = (1..7).toSet(),
                    hour = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    sourceIds = state.enabledSources,
                    recentDays = if (state.limitType == BackupLimit.TYPE_RECENT_DAYS) {
                        state.limitValue
                    } else {
                        0
                    },
                ),
            ),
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
        )
    }
}
