package uback.rodvieirasilva.github.io.ui

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.SettingsFiles
import uback.rodvieirasilva.github.io.ui.components.ActionRow
import uback.rodvieirasilva.github.io.ui.components.InfoText
import uback.rodvieirasilva.github.io.ui.components.SectionCard

/** Whole-settings JSON export and import. */
@Composable
internal fun ConfigurationCard(
    state: AppState,
    onStateChange: (AppState) -> Unit,
) {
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
}
