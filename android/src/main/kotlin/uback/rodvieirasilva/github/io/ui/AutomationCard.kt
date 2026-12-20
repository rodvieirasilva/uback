package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import uback.rodvieirasilva.github.io.schedule.AutomationGates
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.settings.SavedSelection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Scheduled backups: any number of recurring windows, each bound to a saved
 * source selection (or the current one), plus save and run-now.
 */
@Composable
internal fun AutomationCard(
    scheduleController: ScheduleController,
    selections: List<SavedSelection>,
    scope: CoroutineScope,
) {
    val enabled by scheduleController.enabled.collectAsState()
    val schedules by scheduleController.schedules.collectAsState()
    val gates by scheduleController.gates.collectAsState()
    val scheduleStatus by scheduleController.status.collectAsState()
    val scheduleMessage by scheduleController.message.collectAsState()
    val setGates: (AutomationGates) -> Unit = scheduleController::updateGates

    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("AUTOMATION")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Scheduled backups", modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = { scheduleController.enabled.value = it },
                    modifier = Modifier.testTag(TestKeys.SCHEDULE_ENABLED),
                )
            }
            for (entry in schedules) {
                HorizontalDivider()
                ScheduleWindowEditor(
                    entry = entry,
                    canRemove = schedules.size > 1,
                    selections = selections,
                    onChange = scheduleController::updateSchedule,
                    onRemove = { scheduleController.removeSchedule(entry.id) },
                    // Persist first: the worker resolves the window by id.
                    onRunNow = {
                        scope.launch {
                            if (scheduleController.save()) scheduleController.runNow(entry.id)
                        }
                    },
                )
            }
            OutlinedButton(
                onClick = scheduleController::addSchedule,
                modifier = Modifier.testTag(TestKeys.ADD_SCHEDULE),
            ) { Text("Add schedule") }
            HorizontalDivider()
            GateSwitch(
                title = "Gallery auto-sync",
                subtitle = "Mirrors new gallery media every 6 hours",
                checked = gates.galleryAutoSync,
                onChange = { setGates(gates.copy(galleryAutoSync = it)) },
                tag = TestKeys.GALLERY_SYNC,
            )
            GateSwitch(
                title = "Wi-Fi only",
                checked = gates.wifiOnly,
                onChange = { setGates(gates.copy(wifiOnly = it)) },
                tag = TestKeys.WIFI_ONLY,
            )
            GateSwitch(
                title = "Charging only",
                checked = gates.chargingOnly,
                onChange = { setGates(gates.copy(chargingOnly = it)) },
                tag = TestKeys.CHARGING_ONLY,
            )
            Field(
                label = "Home Wi-Fi SSID (optional)",
                value = gates.homeSsid,
                onChange = { setGates(gates.copy(homeSsid = it)) },
                modifier = Modifier.testTag(TestKeys.HOME_SSID),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Minimum battery", modifier = Modifier.weight(1f))
                Text("${gates.batteryFloorPercent}%", style = MaterialTheme.typography.bodySmall)
            }
            Slider(
                value = gates.batteryFloorPercent.toFloat(),
                onValueChange = {
                    setGates(gates.copy(batteryFloorPercent = it.roundToInt().coerceIn(10, 50)))
                },
                valueRange = 10f..50f,
                steps = 7,
                modifier = Modifier.testTag(TestKeys.BATTERY_FLOOR),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { scope.launch { scheduleController.save() } },
                    modifier = Modifier.testTag(TestKeys.SAVE_SCHEDULE),
                ) { Text("Save schedule") }
                OutlinedButton(
                    onClick = { scheduleController.runNow() },
                    modifier = Modifier.testTag(TestKeys.RUN_NOW),
                ) { Text("Run now") }
            }
            val next = (scheduleStatus["nextRunAtMs"] as? Number)?.toLong() ?: 0L
            Text(
                buildString {
                    append("State: ").append(scheduleStatus["state"] ?: "idle")
                    if (next > 0L) {
                        append(" • next ").append(
                            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                                .format(Date(next)),
                        )
                    }
                },
                style = MaterialTheme.typography.bodySmall,
            )
            scheduleMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun GateSwitch(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    tag: String,
    subtitle: String? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}
