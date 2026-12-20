package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CoroutineScope
import uback.rodvieirasilva.github.io.chat.telegram.TelegramConnectController
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.CustomFolderEntry
import uback.rodvieirasilva.github.io.settings.SavedSelection
import uback.rodvieirasilva.github.io.settings.SettingsFiles
import uback.rodvieirasilva.github.io.ui.components.ActionRow
import uback.rodvieirasilva.github.io.ui.components.InfoText
import uback.rodvieirasilva.github.io.ui.components.ScreenColumn
import uback.rodvieirasilva.github.io.ui.components.SectionCard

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
    // Only offer the integrations this build actually declares.
    val hasTelegram = SourceTreeConfig.hasFamily(availableSourceIds, "telegram")
    val hasWhatsapp = SourceTreeConfig.hasFamily(availableSourceIds, "whatsapp") ||
        SourceTreeConfig.hasFamily(availableSourceIds, "whatsapp_business")

    ScreenColumn {
        DestinationsCard(
            destinations = state.destinations,
            onChange = { onStateChange(state.copy(destinations = it)) },
        )

        RetentionCard(
            retention = state.retention,
            onChange = { onStateChange(state.copy(retention = it)) },
            availableSourceIds = availableSourceIds,
        )

        if (hasTelegram) TelegramCard(telegramController, scope)

        AutomationCard(
            scheduleController = scheduleController,
            selections = state.savedSelections,
            scope = scope,
        )

        val context = LocalContext.current
        val files = remember { SettingsFiles(context) }
        var configMessage by remember { mutableStateOf<String?>(null) }
        SectionCard(title = "CONFIGURATION") {
            InfoText(files.path())
            ActionRow {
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
            configMessage?.let { InfoText(it) }
        }

        SectionCard(title = "CHAT APPS & DEVICE") {
            if (hasWhatsapp) {
                Field(
                    label = "WhatsApp 64-digit backup key",
                    value = state.whatsappKey,
                    secret = true,
                    onChange = { onStateChange(state.copy(whatsappKey = it)) },
                )
            } else {
                InfoText("No WhatsApp source in this configuration.")
            }
            Field(
                label = "Device folder (empty = device name)",
                value = state.deviceFolder,
                onChange = { onStateChange(state.copy(deviceFolder = it)) },
            )
        }

        SectionCard(title = "CUSTOM FOLDERS") {
            var editingId by remember { mutableStateOf<String?>(null) }
            for (folder in state.customFolders) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(folder.displayName, style = MaterialTheme.typography.bodyMedium)
                        InfoText(folder.relativePath)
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
                            retention = draft.retention,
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

        SectionCard(title = "SELECTIONS") {
            for (selection in state.savedSelections) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(selection.name, style = MaterialTheme.typography.bodyMedium)
                        InfoText("${selection.sourceIds.size} sources")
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

        SectionCard(title = "PERMISSIONS") {
            InfoText(
                "media: ${permissions["hasMedia"] == true} • " +
                    "all files: ${permissions["hasAllFiles"] == true} • " +
                    "notifications: ${permissions["hasNotifications"] == true}",
            )
            ActionRow {
                OutlinedButton(onClick = onRequestPermissions) { Text("Grant") }
                OutlinedButton(onClick = onOpenAllFiles) { Text("All files") }
            }
        }

        InfoText("UBack $versionLabel")
    }
}
