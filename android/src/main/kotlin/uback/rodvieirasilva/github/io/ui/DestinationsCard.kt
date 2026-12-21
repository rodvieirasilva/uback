package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uback.rodvieirasilva.github.io.settings.DestinationSettings
import uback.rodvieirasilva.github.io.settings.DestinationStore
import uback.rodvieirasilva.github.io.transfer.DestinationTester
import uback.rodvieirasilva.github.io.transfer.destinationType
import uback.rodvieirasilva.github.io.transfer.destinationTypes
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import uback.rodvieirasilva.github.io.ui.components.Field

/**
 * Destination list: every enabled entry receives the same backup, in order.
 * Add, remove, disable or edit each one; the last one can never be removed.
 */
@Composable
internal fun DestinationsCard(
    destinations: List<DestinationSettings>,
    onChange: (List<DestinationSettings>) -> Unit,
) {
    SectionCard(
        title = "DESTINATIONS",
        subtitle = "Every enabled destination receives the same backup, in order. In crop " +
            "mode local files are deleted only after the last destination is verified.",
    ) {
        destinations.forEachIndexed { index, dest ->
            if (index > 0) HorizontalDivider()
            DestinationEditor(
                dest = dest,
                canRemove = destinations.size > 1,
                onChange = { updated ->
                    onChange(destinations.map { if (it.id == dest.id) updated else it })
                },
                onRemove = { onChange(destinations.filter { it.id != dest.id }) },
            )
        }
        OutlinedButton(
            onClick = {
                val name = "Destination ${destinations.size + 1}"
                val newDest = DestinationSettings(
                    id = DestinationStore.nextId(destinations, name),
                    name = name,
                )
                onChange(destinations + newDest)
            },
            modifier = Modifier.testTag(TestKeys.ADD_DESTINATION),
        ) { Text("Add destination") }
    }
}

@Composable
private fun DestinationEditor(
    dest: DestinationSettings,
    canRemove: Boolean,
    onChange: (DestinationSettings) -> Unit,
    onRemove: () -> Unit,
) {
    val destType = destinationType(dest.type)
    val scope = rememberCoroutineScope()
    var testing by remember(dest.id) { mutableStateOf(false) }
    var testResult by remember(dest.id) { mutableStateOf<String?>(null) }
    Column(Modifier.testTag(TestKeys.destinationCard(dest.id)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    dest.name.ifBlank { "Destination" },
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    "${destType.label} • ${dest.host.ifBlank { "not configured" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Switch(
                checked = dest.enabled,
                onCheckedChange = { onChange(dest.copy(enabled = it)) },
                modifier = Modifier.testTag(TestKeys.destinationEnabled(dest.id)),
            )
            IconButton(
                onClick = onRemove,
                enabled = canRemove,
                modifier = Modifier.testTag(TestKeys.destinationRemove(dest.id)),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove ${dest.name}")
            }
        }
        Field(
            label = "Name",
            value = dest.name,
            onChange = { onChange(dest.copy(name = it)) },
            modifier = Modifier.testTag(TestKeys.destinationName(dest.id)),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (type in destinationTypes) {
                FilterChip(
                    selected = dest.type == type.id,
                    onClick = { onChange(dest.copy(type = type.id, port = type.defaultPort)) },
                    label = { Text(type.label) },
                )
            }
        }
        Field(
            label = destType.hostLabel,
            value = dest.host,
            onChange = { onChange(dest.copy(host = it)) },
        )
        if (destType.showsPort) {
            Field(
                label = "Port",
                value = dest.port.toString(),
                numeric = true,
                onChange = { text ->
                    text.toIntOrNull()?.let { port -> onChange(dest.copy(port = port)) }
                },
            )
        }
        Field(
            label = destType.shareLabel,
            value = dest.share,
            onChange = { onChange(dest.copy(share = it)) },
        )
        Field(
            label = destType.basePathLabel,
            value = dest.basePath,
            onChange = { onChange(dest.copy(basePath = it)) },
        )
        Field(
            label = destType.userLabel,
            value = dest.username,
            onChange = { onChange(dest.copy(username = it)) },
        )
        var showPassword by remember(dest.id) { mutableStateOf(false) }
        Field(
            label = destType.secretLabel,
            value = dest.password,
            secret = !showPassword,
            trailing = {
                TextButton(onClick = { showPassword = !showPassword }) {
                    Text(if (showPassword) "Hide" else "Show")
                }
            },
            onChange = { onChange(dest.copy(password = it)) },
        )
        Field(
            label = destType.domainLabel,
            value = dest.domain,
            onChange = { onChange(dest.copy(domain = it)) },
        )
        if (destType.showsParallel) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Parallel small files", modifier = Modifier.weight(1f))
                Switch(
                    checked = dest.parallel,
                    onCheckedChange = { onChange(dest.copy(parallel = it)) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = {
                    scope.launch {
                        testing = true
                        testResult = null
                        testResult = DestinationTester.test(dest).fold(
                            onSuccess = { "Connected: $it" },
                            onFailure = { "Failed: ${it.message}" },
                        )
                        testing = false
                    }
                },
                enabled = !testing && dest.isConfigured(),
                modifier = Modifier.testTag(TestKeys.destinationTest(dest.id)),
            ) { Text(if (testing) "Testing..." else "Test connection") }
            testResult?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}
