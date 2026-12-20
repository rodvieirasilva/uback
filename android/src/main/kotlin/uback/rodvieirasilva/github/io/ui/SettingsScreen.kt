package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import uback.rodvieirasilva.github.io.chat.telegram.TelegramConnectController
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.CustomFolderEntry
import uback.rodvieirasilva.github.io.settings.SavedSelection
import uback.rodvieirasilva.github.io.settings.SettingsFiles
import uback.rodvieirasilva.github.io.settings.DestinationSettings
import uback.rodvieirasilva.github.io.transfer.S3BackupClient
import uback.rodvieirasilva.github.io.transfer.SmbTransferClient
import uback.rodvieirasilva.github.io.transfer.destinationType
import uback.rodvieirasilva.github.io.transfer.destinationTypes

@Composable
fun SettingsScreen(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onPickFolder: ((String?) -> Unit) -> Unit,
    versionLabel: String,
    scheduleController: ScheduleController,
    telegramController: TelegramConnectController,
    scope: CoroutineScope,
    availableSourceIds: Set<String>,
) {
    val dest = state.destination
    fun updateDestination(transform: (DestinationSettings) -> DestinationSettings) {
        onStateChange(state.copy(destination = transform(dest)))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("DESTINATION")
                val destType = destinationType(dest.type)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (type in destinationTypes) {
                        FilterChip(
                            selected = dest.type == type.id,
                            onClick = {
                                updateDestination { it.copy(type = type.id, port = type.defaultPort) }
                            },
                            label = { Text(type.label) },
                        )
                    }
                }
                Field(
                    label = destType.hostLabel,
                    value = dest.host,
                    onChange = { updateDestination { d -> d.copy(host = it) } },
                )
                if (destType.showsPort) {
                    Field(
                        label = "Port",
                        value = dest.port.toString(),
                        numeric = true,
                        onChange = { text ->
                            text.toIntOrNull()?.let { port ->
                                updateDestination { it.copy(port = port) }
                            }
                        },
                    )
                }
                Field(
                    label = destType.shareLabel,
                    value = dest.share,
                    onChange = { updateDestination { d -> d.copy(share = it) } },
                )
                Field(
                    label = destType.basePathLabel,
                    value = dest.basePath,
                    onChange = { updateDestination { d -> d.copy(basePath = it) } },
                )
                Field(
                    label = destType.userLabel,
                    value = dest.username,
                    onChange = { updateDestination { d -> d.copy(username = it) } },
                )
                var showPassword by remember { mutableStateOf(false) }
                Field(
                    label = destType.secretLabel,
                    value = dest.password,
                    secret = !showPassword,
                    trailing = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) "Hide" else "Show")
                        }
                    },
                    onChange = { updateDestination { d -> d.copy(password = it) } },
                )
                Field(
                    label = destType.domainLabel,
                    value = dest.domain,
                    onChange = { updateDestination { d -> d.copy(domain = it) } },
                )
                if (destType.showsParallel) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Parallel small files", modifier = Modifier.weight(1f))
                        Switch(
                            checked = dest.parallel,
                            onCheckedChange = { on -> updateDestination { it.copy(parallel = on) } },
                        )
                    }
                }
            }
        }

        TelegramCard(telegramController, scope)

        AutomationCard(scheduleController, scope)

        val context = LocalContext.current
        val files = remember { SettingsFiles(context) }
        var configMessage by remember { mutableStateOf<String?>(null) }
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("CONFIGURATION")
                Text(
                    files.path(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            configMessage = runCatching { "Exported to ${files.export(state)}" }
                                .getOrElse { "Export failed: ${it.message}" }
                        },
                    ) { Text("Export JSON") }
                    OutlinedButton(
                        onClick = {
                            files.import(state)
                                .onSuccess { imported ->
                                    onStateChange(imported)
                                    configMessage = "Imported"
                                }
                                .onFailure { error ->
                                    configMessage = "Import failed: ${error.message}"
                                }
                        },
                    ) { Text("Import JSON") }
                }
                configMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("CHAT APPS & DEVICE")
                val hasWhatsapp = SourceTreeConfig.hasFamily(availableSourceIds, "whatsapp") ||
                    SourceTreeConfig.hasFamily(availableSourceIds, "whatsapp_business")
                if (hasWhatsapp) {
                    Field(
                        label = "WhatsApp 64-digit backup key",
                        value = state.whatsappKey,
                        secret = true,
                        onChange = { onStateChange(state.copy(whatsappKey = it)) },
                    )
                } else {
                    Text(
                        "No WhatsApp source in this configuration.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Field(
                    label = "Device folder (empty = device name)",
                    value = state.deviceFolder,
                    onChange = { onStateChange(state.copy(deviceFolder = it)) },
                )
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("CUSTOM FOLDERS")
                for (folder in state.customFolders) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(folder.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(folder.relativePath, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(
                            onClick = {
                                onStateChange(
                                    state.copy(
                                        customFolders = state.customFolders.filter { it.id != folder.id },
                                        enabledSources = state.enabledSources - folder.id,
                                    ),
                                )
                            },
                        ) { Text("Remove") }
                    }
                }
                var folderPath by remember { mutableStateOf("") }
                var folderName by remember { mutableStateOf("") }
                Field(label = "Folder path", value = folderPath, onChange = { folderPath = it })
                OutlinedButton(onClick = { onPickFolder { picked -> if (picked != null) folderPath = picked } }) {
                    Text("Browse folder")
                }
                Field(label = "Display name (optional)", value = folderName, onChange = { folderName = it })
                OutlinedButton(
                    onClick = {
                        val entry = CustomFolderEntry.create(folderPath, folderName)
                        if (entry != null && state.customFolders.none { it.id == entry.id }) {
                            onStateChange(
                                state.copy(
                                    customFolders = state.customFolders + entry,
                                    enabledSources = state.enabledSources + entry.id,
                                ),
                            )
                            folderPath = ""
                            folderName = ""
                        }
                    },
                ) { Text("Add folder") }
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("SELECTIONS")
                for (selection in state.savedSelections) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(selection.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${selection.sourceIds.size} sources",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(
                            onClick = {
                                onStateChange(state.copy(enabledSources = selection.sourceIds))
                            },
                        ) { Text("Apply") }
                        TextButton(
                            onClick = {
                                onStateChange(
                                    state.copy(
                                        savedSelections = state.savedSelections
                                            .filter { it.id != selection.id },
                                    ),
                                )
                            },
                        ) { Text("Delete") }
                    }
                }
                var selectionName by remember { mutableStateOf("") }
                Field(
                    label = "Selection name",
                    value = selectionName,
                    onChange = { selectionName = it },
                )
                OutlinedButton(
                    onClick = {
                        SavedSelection.create(selectionName, state.enabledSources)?.let { created ->
                            onStateChange(
                                state.copy(
                                    savedSelections = state.savedSelections
                                        .filter { it.id != created.id } + created,
                                ),
                            )
                            selectionName = ""
                        }
                    },
                ) { Text("Save current selection") }
            }
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("PERMISSIONS")
                Text(
                    "media: ${permissions["hasMedia"] == true} • " +
                        "all files: ${permissions["hasAllFiles"] == true} • " +
                        "notifications: ${permissions["hasNotifications"] == true}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRequestPermissions) { Text("Grant") }
                    OutlinedButton(onClick = onOpenAllFiles) { Text("All files") }
                }
            }
        }

        Text(
            "UBack $versionLabel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
