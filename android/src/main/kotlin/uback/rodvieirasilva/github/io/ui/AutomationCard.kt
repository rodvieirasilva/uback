package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import uback.rodvieirasilva.github.io.schedule.ScheduleController

/** Daily schedule window: enable, time, save and run-now. */
@Composable
internal fun AutomationCard(scheduleController: ScheduleController, scope: CoroutineScope) {
        val scheduleEnabled by scheduleController.enabled.collectAsState()
        val scheduleHour by scheduleController.hour.collectAsState()
        val scheduleMinute by scheduleController.minute.collectAsState()
        val scheduleStatus by scheduleController.status.collectAsState()
        val scheduleMessage by scheduleController.message.collectAsState()
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("AUTOMATION")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Scheduled backups", modifier = Modifier.weight(1f))
                    Switch(
                        checked = scheduleEnabled,
                        onCheckedChange = { scheduleController.enabled.value = it },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(
                        label = "Hour",
                        value = scheduleHour.toString(),
                        numeric = true,
                        modifier = Modifier.weight(1f),
                        onChange = { text ->
                            text.toIntOrNull()?.let { scheduleController.hour.value = it.coerceIn(0, 23) }
                        },
                    )
                    Field(
                        label = "Minute",
                        value = scheduleMinute.toString(),
                        numeric = true,
                        modifier = Modifier.weight(1f),
                        onChange = { text ->
                            text.toIntOrNull()?.let { scheduleController.minute.value = it.coerceIn(0, 59) }
                        },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { scope.launch { scheduleController.save() } }) {
                        Text("Save schedule")
                    }
                    OutlinedButton(onClick = { scheduleController.runNow() }) { Text("Run now") }
                }
                val next = (scheduleStatus["nextRunAtMs"] as? Number)?.toLong() ?: 0L
                Text(
                    buildString {
                        append("State: ").append(scheduleStatus["state"] ?: "idle")
                        if (next > 0L) {
                            append(" • next ").append(
                                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                                    .format(java.util.Date(next)),
                            )
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                scheduleMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
}
