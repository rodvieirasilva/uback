package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import uback.rodvieirasilva.github.io.settings.RetentionSettings
import uback.rodvieirasilva.github.io.ui.components.SectionCard

/**
 * Snapshot retention per source family. Only timestamped snapshot folders are
 * pruned; media keeps its YYYY/MM layout.
 */
@Composable
internal fun RetentionCard(
    retention: Map<String, Int>,
    onChange: (Map<String, Int>) -> Unit,
    availableSourceIds: Set<String> = emptySet(),
) {
    val values = RetentionSettings.normalize(retention)
    SectionCard(
        title = "RETENTION",
        modifier = Modifier.testTag(TestKeys.RETENTION),
        subtitle = "Timestamped snapshots kept per source type on each destination. Older " +
            "folders are removed after a successful backup and an unchanged snapshot is not " +
            "copied again. A source can override its type in the source options.",
    ) {
        for ((key, label) in RetentionSettings.rows) {
            if (!isRelevant(key, availableSourceIds)) continue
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

/** Only show quotas for source families the configuration actually declares. */
private fun isRelevant(key: String, ids: Set<String>): Boolean {
    if (ids.isEmpty()) return true
    return when (key) {
        RetentionSettings.SERVICES -> SourceTreeConfig.hasFamily(ids, "services")
        RetentionSettings.WHATSAPP ->
            SourceTreeConfig.hasFamily(ids, "whatsapp") ||
                SourceTreeConfig.hasFamily(ids, "whatsapp_business")
        RetentionSettings.CONTACTS -> SourceTreeConfig.hasFamily(ids, "snapshots.contacts")
        RetentionSettings.SMS -> SourceTreeConfig.hasFamily(ids, "snapshots.sms")
        RetentionSettings.CALL_LOGS -> SourceTreeConfig.hasFamily(ids, "snapshots.call_logs")
        else -> true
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
