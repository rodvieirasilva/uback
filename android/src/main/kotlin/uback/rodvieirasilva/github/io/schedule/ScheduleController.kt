package uback.rodvieirasilva.github.io.schedule

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.discovery.MediaDiscovery
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.settings.DeviceFolder

/**
 * Native Automation controller: loads the saved window, saves a daily window
 * from the current settings and triggers a run now. All WorkManager work stays
 * in [ScheduleWork].
 */
class ScheduleController(
    private val context: Context,
    private val prefs: AppPreferences,
) {
    val enabled = MutableStateFlow(false)
    val hour = MutableStateFlow(3)
    val minute = MutableStateFlow(0)
    val status = MutableStateFlow<Map<String, Any?>>(emptyMap())
    val message = MutableStateFlow<String?>(null)

    suspend fun refresh() {
        withContext(Dispatchers.IO) {
            ScheduleConfigStore.load(context)?.let { config ->
                enabled.value = config.enabled
                config.schedules.firstOrNull()?.let { entry ->
                    hour.value = entry.hour
                    minute.value = entry.minute
                }
            }
            status.value = ScheduleWork.status(context)
        }
    }

    suspend fun save(): Boolean = withContext(Dispatchers.IO) {
        val state = prefs.load()
        val deviceFolder = DeviceFolder.resolve(
            state,
            MediaDiscovery.getDeviceName(context),
        )
        val config = ScheduleDraft.build(
            state = state,
            enabled = enabled.value,
            hour = hour.value,
            minute = minute.value,
            deviceFolder = deviceFolder,
        )
        if (!ScheduleConfigStore.save(context, config)) {
            message.value = "Unable to save the schedule"
            return@withContext false
        }
        if (config.enabled) {
            ScheduleWork.enqueue(context, config)
            message.value = "Scheduled daily at %02d:%02d".format(hour.value, minute.value)
        } else {
            ScheduleWork.cancel(context)
            message.value = "Schedule disabled"
        }
        status.value = ScheduleWork.status(context)
        true
    }

    fun runNow() {
        ScheduleWork.runNow(context, ScheduleWork.NOW_ID)
        message.value = "Scheduled run requested"
    }
}
