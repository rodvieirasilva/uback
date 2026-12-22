package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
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
import uback.rodvieirasilva.github.io.settings.SavedSelection
import uback.rodvieirasilva.github.io.ui.components.EmptyState
import uback.rodvieirasilva.github.io.ui.components.InfoText
import uback.rodvieirasilva.github.io.ui.components.SectionCard

/** Rows shown before the list is collapsed behind "Show all". */
private const val COLLAPSED_SELECTIONS = 3

/**
 * Named source selections saved from the Backup screen. A selection bound to a
 * schedule window cannot be deleted: the window resolves its sources by id.
 */
@Composable
internal fun SelectionsCard(
    selections: List<SavedSelection>,
    referencedSelectionIds: Set<String>,
    onChange: (List<SavedSelection>) -> Unit,
    onApply: (Set<String>) -> Unit,
) {
    SectionCard(
        title = "SELECTIONS",
        modifier = Modifier.testTag(TestKeys.SELECTIONS_CARD),
    ) {
        if (selections.isEmpty()) {
            EmptyState("No saved selections yet. Save one from the Backup screen.")
        }
        var showAll by remember { mutableStateOf(false) }
        val visible = if (showAll) selections else selections.take(COLLAPSED_SELECTIONS)
        for (selection in visible) {
            val referenced = selection.id in referencedSelectionIds
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag(TestKeys.selectionRow(selection.id)),
            ) {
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
        if (selections.size > COLLAPSED_SELECTIONS) {
            TextButton(
                onClick = { showAll = !showAll },
                modifier = Modifier.testTag(TestKeys.SHOW_ALL_SELECTIONS),
            ) {
                Text(if (showAll) "Show less" else "Show all (${selections.size})")
            }
        }
    }
}
