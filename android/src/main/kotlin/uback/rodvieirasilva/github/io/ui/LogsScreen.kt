package uback.rodvieirasilva.github.io.ui

import androidx.compose.runtime.Composable
import uback.rodvieirasilva.github.io.ui.components.ScreenColumn

/** Execution logs live in their own tab, not buried in Settings. */
@Composable
internal fun LogsScreen() {
    ScreenColumn {
        HistoryCard()
    }
}
