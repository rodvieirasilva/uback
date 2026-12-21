package uback.rodvieirasilva.github.io.ui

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
import androidx.compose.ui.platform.testTag
import uback.rodvieirasilva.github.io.settings.CustomFolderEntry
import uback.rodvieirasilva.github.io.ui.components.InfoText
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import uback.rodvieirasilva.github.io.ui.components.Field

/** User-added source folders, each with optional export overrides. */
@Composable
internal fun SourcesCard(
    folders: List<CustomFolderEntry>,
    enabledSources: Set<String>,
    onPickFolder: ((String?) -> Unit) -> Unit,
    onChange: (List<CustomFolderEntry>, Set<String>) -> Unit,
) {
    SectionCard(
        title = "SOURCES",
        subtitle = "Extra folders outside the built-in catalog. Each one becomes a backup source.",
    ) {
        var editingId by remember { mutableStateOf<String?>(null) }
        for (folder in folders) {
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
                        onChange(folders.filter { it.id != folder.id }, enabledSources - folder.id)
                    },
                ) { Text("Remove") }
            }
            if (editingId == folder.id) {
                CustomFolderOptionsEditor(
                    entry = folder,
                    onChange = { updated ->
                        onChange(
                            folders.map { if (it.id == folder.id) updated else it },
                            enabledSources,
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
                if (entry != null && folders.none { it.id == entry.id }) {
                    onChange(folders + entry, enabledSources + entry.id)
                    draft = CustomFolderEntry("", "", "", "")
                }
            },
        ) { Text("Add folder") }
    }
}
