package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uback.rodvieirasilva.github.io.schedule.ScheduleEntry
import uback.rodvieirasilva.github.io.settings.SavedSelection
import uback.rodvieirasilva.github.io.ui.components.Field

private val weekdayLabels = listOf("M", "T", "W", "T", "F", "S", "S")
private val weekdayNames = listOf(
    "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
)

/** One backup window: enable, weekdays, time and the source selection it runs. */
@Composable
internal fun ScheduleWindowEditor(
    entry: ScheduleEntry,
    canRemove: Boolean,
    selections: List<SavedSelection>,
    onChange: (ScheduleEntry) -> Unit,
    onRemove: () -> Unit,
    onRunNow: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TestKeys.scheduleWindow(entry.id)),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Window ${entry.id}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = entry.enabled,
                onCheckedChange = { onChange(entry.copy(enabled = it)) },
                modifier = Modifier.testTag(TestKeys.scheduleEnabled(entry.id)),
            )
            IconButton(
                onClick = onRunNow,
                modifier = Modifier.testTag(TestKeys.scheduleRunNow(entry.id)),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Run window ${entry.id} now")
            }
            IconButton(
                onClick = onRemove,
                enabled = canRemove,
                modifier = Modifier.testTag(TestKeys.scheduleRemove(entry.id)),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove window ${entry.id}")
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (day in 1..7) {
                FilterChip(
                    selected = day in entry.days,
                    onClick = {
                        val days = if (day in entry.days) entry.days - day else entry.days + day
                        onChange(entry.copy(days = days))
                    },
                    label = { Text(weekdayLabels[day - 1]) },
                    modifier = Modifier
                        .testTag(TestKeys.scheduleDay(entry.id, day))
                        .semantics { contentDescription = weekdayNames[day - 1] },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(
                label = "Hour",
                value = entry.hour.toString(),
                numeric = true,
                modifier = Modifier.weight(1f),
                onChange = { text ->
                    text.toIntOrNull()?.let { onChange(entry.copy(hour = it.coerceIn(0, 23))) }
                },
            )
            Field(
                label = "Minute",
                value = entry.minute.toString(),
                numeric = true,
                modifier = Modifier.weight(1f),
                onChange = { text ->
                    text.toIntOrNull()?.let { onChange(entry.copy(minute = it.coerceIn(0, 59))) }
                },
            )
        }
        SelectionPicker(entry, selections, onChange)
        Text(
            summary(entry, selections),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        var advanced by remember(entry.id) { mutableStateOf(false) }
        TextButton(
            onClick = { advanced = !advanced },
            modifier = Modifier.testTag(TestKeys.scheduleAdvanced(entry.id)),
        ) { Text(if (advanced) "Fewer options" else "More options") }
        if (advanced) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(
                    label = "Recent days",
                    value = entry.recentDays.toString(),
                    numeric = true,
                    modifier = Modifier.weight(1f),
                    onChange = { text ->
                        text.toIntOrNull()?.let {
                            onChange(entry.copy(recentDays = it.coerceAtLeast(0)))
                        }
                    },
                )
                Field(
                    label = "Batch limit",
                    value = entry.batchLimit?.toString() ?: "",
                    numeric = true,
                    modifier = Modifier.weight(1f),
                    onChange = { text ->
                        onChange(entry.copy(batchLimit = text.toIntOrNull()?.coerceAtLeast(0)))
                    },
                )
            }
            Field(
                label = "Max minutes",
                value = entry.maxRunMinutes?.toString() ?: "",
                numeric = true,
                onChange = { text ->
                    onChange(entry.copy(maxRunMinutes = text.toIntOrNull()?.coerceAtLeast(0)))
                },
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for ((value, label) in listOf<Pair<String?, String>>(
                    null to "Inherit",
                    "copy" to "Copy",
                    "crop" to "Crop",
                )) {
                    FilterChip(
                        selected = entry.mode == value,
                        onClick = { onChange(entry.copy(mode = value)) },
                        label = { Text(label) },
                        modifier = Modifier.testTag(TestKeys.scheduleMode(entry.id, value ?: "inherit")),
                    )
                }
            }
            Text(
                "Empty limit fields inherit the global value; 0 means unlimited.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SelectionPicker(
    entry: ScheduleEntry,
    selections: List<SavedSelection>,
    onChange: (ScheduleEntry) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val name = selections.firstOrNull { it.id == entry.selectionId }?.name ?: "Current selection"
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestKeys.scheduleSelection(entry.id)),
        ) {
            Text(
                "Sources: $name",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Current selection") },
                onClick = {
                    open = false
                    onChange(entry.copy(selectionId = ""))
                },
                modifier = Modifier.testTag(TestKeys.scheduleSelectionOption(entry.id, "")),
            )
            for (selection in selections) {
                DropdownMenuItem(
                    text = { Text(selection.name) },
                    onClick = {
                        open = false
                        onChange(entry.copy(selectionId = selection.id))
                    },
                    modifier = Modifier.testTag(
                        TestKeys.scheduleSelectionOption(entry.id, selection.id),
                    ),
                )
            }
        }
    }
}

private fun summary(entry: ScheduleEntry, selections: List<SavedSelection>): String {
    val days = when {
        entry.days.size == 7 -> "Every day"
        entry.days.isEmpty() -> "No days"
        else -> entry.days.sorted().joinToString(" ") { weekdayLabels[it - 1] }
    }
    val time = "%02d:%02d".format(entry.hour, entry.minute)
    val count = selections.firstOrNull { it.id == entry.selectionId }?.sourceIds?.size
        ?: entry.sourceIds.size
    return "$days • $time" + if (count > 0) " • $count sources" else ""
}
