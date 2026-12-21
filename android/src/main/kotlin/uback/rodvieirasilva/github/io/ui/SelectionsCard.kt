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
import uback.rodvieirasilva.github.io.settings.SavedSelection
import uback.rodvieirasilva.github.io.ui.components.InfoText
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import uback.rodvieirasilva.github.io.ui.components.Field

/**
 * Named source selections. A selection bound to a schedule window cannot be
 * deleted: the window resolves its sources by id.
 */
@Composable
internal fun SelectionsCard(
    selections: List<SavedSelection>,
    enabledSources: Set<String>,
    referencedSelectionIds: Set<String>,
    onChange: (List<SavedSelection>) -> Unit,
    onApply: (Set<String>) -> Unit,
) {
    SectionCard(title = "SELECTIONS") {
        for (selection in selections) {
            val referenced = selection.id in referencedSelectionIds
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(selection.name, style = MaterialTheme.typography.bodyMedium)
                    InfoText(
                        if (referenced) {
                            "${selection.sourceIds.size} sources • used by a schedule window"
                        } else {
                            "${selection.sourceIds.size} sources"
                        },
                    )
                }
                TextButton(onClick = { onApply(selection.sourceIds) }) { Text("Apply") }
                TextButton(
                    onClick = { onChange(selections.filter { it.id != selection.id }) },
                    enabled = !referenced,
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
                SavedSelection.create(selectionName, enabledSources)?.let { created ->
                    onChange(selections.filter { it.id != created.id } + created)
                    selectionName = ""
                }
            },
        ) { Text("Save current selection") }
    }
}
