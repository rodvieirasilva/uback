package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import kotlin.math.roundToInt
import uback.rodvieirasilva.github.io.ui.components.Field

/**
 * When a backup may run: network, charging and battery gates. The values live
 * in [ScheduleController.gates] and are persisted with the schedule.
 */
@Composable
internal fun ConnectionCard(scheduleController: ScheduleController) {
    val gates by scheduleController.gates.collectAsState()
    val setGates = scheduleController::updateGates

    SectionCard(
        title = "CONNECTION",
        subtitle = "Conditions a scheduled backup waits for before it starts.",
    ) {
        TaggedSwitchRow(
            title = "Wi-Fi only",
            checked = gates.wifiOnly,
            onChange = { setGates(gates.copy(wifiOnly = it)) },
            tag = TestKeys.WIFI_ONLY,
        )
        Field(
            label = "Home Wi-Fi SSID (optional)",
            value = gates.homeSsid,
            onChange = { setGates(gates.copy(homeSsid = it)) },
            modifier = Modifier.testTag(TestKeys.HOME_SSID),
        )
        TaggedSwitchRow(
            title = "Charging only",
            checked = gates.chargingOnly,
            onChange = { setGates(gates.copy(chargingOnly = it)) },
            tag = TestKeys.CHARGING_ONLY,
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
    }
}
