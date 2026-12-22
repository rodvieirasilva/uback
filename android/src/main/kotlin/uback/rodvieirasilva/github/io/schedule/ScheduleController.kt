package uback.rodvieirasilva.github.io.schedule

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.discovery.MediaDiscovery
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.settings.DeviceFolder

/**
 * Native Automation controller: loads the saved windows, saves the edited list
 * and triggers a run now. All WorkManager work stays in [ScheduleWork].
 */
class ScheduleController(
    private val context: Context,
    private val prefs: AppPreferences,
) {
    val enabled = MutableStateFlow(false)
    val schedules = MutableStateFlow<List<ScheduleEntry>>(listOf(ScheduleEntry(id = "daily")))
    val gates = MutableStateFlow(AutomationGates())
    val status = MutableStateFlow<Map<String, Any?>>(emptyMap())
    val message = MutableStateFlow<String?>(null)

    suspend fun refresh() {
        withContext(Dispatchers.IO) {
            val config = ScheduleConfigStore.load(context)
            if (config != null) {
                enabled.value = config.enabled
                if (config.schedules.isNotEmpty()) schedules.value = config.schedules
                gates.value = AutomationGates(
                    wifiOnly = config.wifiOnly,
                    chargingOnly = config.chargingOnly,
                    homeSsid = resolveHomeSsid(config.homeSsid, prefs.homeSsidDefault),
                    batteryFloorPercent = config.batteryFloorPercent,
                    galleryAutoSync = config.galleryAutoSync,
                )
            } else {
                // Nothing saved yet: show the build's [schedule] defaults
                // (home SSID, Wi-Fi only) instead of empty gates.
                gates.value = AutomationGates(
                    wifiOnly = prefs.wifiOnlyDefault,
                    homeSsid = prefs.homeSsidDefault,
                )
            }
            status.value = ScheduleWork.status(context)
        }
    }

    fun updateGates(updated: AutomationGates) {
        gates.value = updated
    }

    fun addSchedule() {
        val entry = ScheduleEntry(id = ScheduleDraft.nextId(schedules.value))
        schedules.value = schedules.value + entry
    }

    fun updateSchedule(updated: ScheduleEntry) {
        schedules.value = schedules.value.map { if (it.id == updated.id) updated else it }
    }

    fun removeSchedule(id: String) {
        if (schedules.value.size <= 1) return
        schedules.value = schedules.value.filterNot { it.id == id }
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
            schedules = schedules.value,
            deviceFolder = deviceFolder,
            gates = gates.value,
            // Keep the fields the Automation card does not edit (rclone engine, ...).
            base = ScheduleConfigStore.load(context) ?: ScheduleConfig(),
        )
        if (!ScheduleConfigStore.save(context, config)) {
            message.value = "Unable to save the schedule"
            return@withContext false
        }
        if (config.enabled) {
            ScheduleWork.enqueue(context, config)
            message.value = "${config.schedules.size} scheduled window(s) saved"
        } else {
            ScheduleWork.cancel(context)
            message.value = "Schedule disabled"
        }
        status.value = ScheduleWork.status(context)
        true
    }

    fun runNow(scheduleId: String = ScheduleWork.NOW_ID) {
        ScheduleWork.runNow(context, scheduleId)
        message.value = "Scheduled run requested"
    }
}
