package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uback.rodvieirasilva.github.io.settings.CustomFolderEntry
import uback.rodvieirasilva.github.io.settings.RetentionSettings
import uback.rodvieirasilva.github.io.transfer.RemoteFormatter
import uback.rodvieirasilva.github.io.ui.components.Field

private val formatterLabels: List<Pair<String, String>> = listOf(
    "" to "Default (by media date)",
    RemoteFormatter.DATE to "Date (YYYY/MM)",
    RemoteFormatter.MIRROR to "Mirror the source tree",
    RemoteFormatter.SNAPSHOT to "Snapshot per run",
    RemoteFormatter.FLAT to "Flat",
    RemoteFormatter.TEMPLATE to "Template",
)

/** Optional per-folder export settings: globs, hidden files, snapshot mode, layout. */
@Composable
internal fun CustomFolderOptionsEditor(
    entry: CustomFolderEntry,
    onChange: (CustomFolderEntry) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(
            label = "Include globs (comma separated)",
            value = entry.includePatterns.joinToString(", "),
            onChange = { onChange(entry.copy(includePatterns = CustomFolderEntry.parsePatterns(it))) },
        )
        SwitchRow(
            title = "Snapshot per run",
            subtitle = "Off mirrors the folder at a stable path",
            checked = entry.snapshot,
            onChange = { onChange(entry.copy(snapshot = it)) },
        )
        SwitchRow(
            title = "Include hidden files",
            checked = entry.includeHidden,
            onChange = { onChange(entry.copy(includeHidden = it)) },
        )
        FormatterDropdown(entry, onChange)
        if (entry.formatter == RemoteFormatter.TEMPLATE) {
            Field(
                label = "Template",
                value = entry.template,
                onChange = { onChange(entry.copy(template = it)) },
            )
        }
        RetentionOverrideDropdown(entry, onChange)
    }
}

/** Per-source snapshot quota; "Type default" uses the global value. */
@Composable
private fun RetentionOverrideDropdown(
    entry: CustomFolderEntry,
    onChange: (CustomFolderEntry) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label = entry.retention?.let { if (it == 0) "All" else "$it" } ?: "Type default"
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestKeys.customFolderRetention(entry.id)),
        ) {
            Text(
                "Snapshots: $label",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Type default") },
                onClick = {
                    open = false
                    onChange(entry.copy(retention = null))
                },
                modifier = Modifier.testTag(TestKeys.customFolderRetentionOption(entry.id, null)),
            )
            for (option in RetentionSettings.options) {
                DropdownMenuItem(
                    text = { Text(if (option == 0) "All" else "$option") },
                    onClick = {
                        open = false
                        onChange(entry.copy(retention = option))
                    },
                    modifier = Modifier.testTag(
                        TestKeys.customFolderRetentionOption(entry.id, option),
                    ),
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun FormatterDropdown(
    entry: CustomFolderEntry,
    onChange: (CustomFolderEntry) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label = formatterLabels.firstOrNull { it.first == entry.formatter }?.second
        ?: entry.formatter.ifBlank { "Default" }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestKeys.customFormatter(entry.id)),
        ) {
            Text(
                "Layout: $label",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((value, text) in formatterLabels) {
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        open = false
                        onChange(entry.copy(formatter = value))
                    },
                    modifier = Modifier.testTag(TestKeys.customFormatterOption(entry.id, value)),
                )
            }
        }
    }
}
