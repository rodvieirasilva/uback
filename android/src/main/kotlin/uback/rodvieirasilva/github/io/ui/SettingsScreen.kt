package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DestinationsCard(
            destinations = state.destinations,
            onChange = { onStateChange(state.copy(destinations = it)) },
        )

        RetentionCard(
            retention = state.retention,
            onChange = { onStateChange(state.copy(retention = it)) },
        )

        TelegramCard(telegramController, scope)

        AutomationCard(
            scheduleController = scheduleController,
            selections = state.savedSelections,
            scope = scope,
        )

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
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                var editingId by remember { mutableStateOf<String?>(null) }
                for (folder in state.customFolders) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(folder.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(folder.relativePath, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(
                            onClick = { editingId = if (editingId == folder.id) null else folder.id },
                            modifier = Modifier.testTag(TestKeys.customFolderOptions(folder.id)),
                        ) { Text(if (editingId == folder.id) "Close" else "Options") }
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
                    if (editingId == folder.id) {
                        CustomFolderOptionsEditor(
                            entry = folder,
                            onChange = { updated ->
                                onStateChange(
                                    state.copy(
                                        customFolders = state.customFolders.map {
                                            if (it.id == folder.id) updated else it
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
                var draft by remember { mutableStateOf(CustomFolderEntry("", "", "", "")) }
                Field(
                    label = "Folder path",
                    value = draft.relativePath,
                    onChange = { draft = draft.copy(relativePath = it) },
                )
                OutlinedButton(
                    onClick = {
                        onPickFolder { picked ->
                            if (picked != null) draft = draft.copy(relativePath = picked)
                        }
                    },
                ) { Text("Browse folder") }
                Field(
                    label = "Display name (optional)",
                    value = draft.displayName,
                    onChange = { draft = draft.copy(displayName = it) },
                )
                CustomFolderOptionsEditor(entry = draft, onChange = { draft = it })
                OutlinedButton(
                    onClick = {
                        val entry = CustomFolderEntry.create(draft.relativePath, draft.displayName)
                            ?.copy(
                                includePatterns = draft.includePatterns,
                                includeHidden = draft.includeHidden,
                                snapshot = draft.snapshot,
                                formatter = draft.formatter,
                                template = draft.template,
                            )
                        if (entry != null && state.customFolders.none { it.id == entry.id }) {
                            onStateChange(
                                state.copy(
                                    customFolders = state.customFolders + entry,
                                    enabledSources = state.enabledSources + entry.id,
                                ),
                            )
                            draft = CustomFolderEntry("", "", "", "")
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
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = onRequestPermissions) { Text("Grant") }
                    OutlinedButton(onClick = onOpenAllFiles) { Text("All files") }
                }
            }
        }

        HistoryCard()

        Text(
            "UBack $versionLabel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
