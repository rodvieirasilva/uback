package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import uback.rodvieirasilva.github.io.settings.RetentionSettings

/**
 * Snapshot retention per source family. Only timestamped snapshot folders are
 * pruned; media keeps its YYYY/MM layout.
 */
@Composable
internal fun RetentionCard(
    retention: Map<String, Int>,
    onChange: (Map<String, Int>) -> Unit,
) {
    val values = RetentionSettings.normalize(retention)
    Card {
        Column(
            Modifier.padding(12.dp).testTag(TestKeys.RETENTION),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionLabel("RETENTION")
            Text(
                "Timestamped snapshots kept per source type on each destination. Older folders " +
                    "are removed after a successful backup and an unchanged snapshot is not " +
                    "copied again. A source can override its type in the source options.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for ((key, label) in RetentionSettings.rows) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    KeepDropdown(
                        key = key,
                        value = values[key] ?: RetentionSettings.defaults.getValue(key),
                        onChange = { onChange(values + (key to it)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun KeepDropdown(key: String, value: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier.testTag(TestKeys.retentionField(key)),
        ) { Text(if (value == 0) "All" else "Keep $value") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in RetentionSettings.options) {
                DropdownMenuItem(
                    text = { Text(if (option == 0) "All" else "$option") },
                    onClick = {
                        open = false
                        onChange(option)
                    },
                    modifier = Modifier.testTag(TestKeys.retentionOption(key, option)),
                )
            }
        }
    }
}
