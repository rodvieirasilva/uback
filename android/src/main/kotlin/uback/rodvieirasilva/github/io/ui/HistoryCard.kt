package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.formatBytes
import uback.rodvieirasilva.github.io.transfer.RemoteStateSync
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Cumulative counters and the last runs recorded in `.uback/state.json`. */
@Composable
internal fun HistoryCard() {
    val context = LocalContext.current
    // SharedPreferences is disk I/O: never read it on the composition thread.
    var history by remember { mutableStateOf<RemoteStateSync.History?>(null) }
    LaunchedEffect(Unit) {
        history = withContext(Dispatchers.IO) { RemoteStateSync.history(context) }
    }
    val snapshot = history ?: return
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("BACKUP HISTORY")
            if (snapshot.totalRuns == 0L) {
                Text(
                    "No runs recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            HistoryLine("Runs", "${snapshot.totalRuns} (${snapshot.successfulRuns} completed)")
            HistoryLine(
                "Files",
                "${snapshot.filesTransferred} transferred • ${snapshot.filesFailed} failed",
            )
            HistoryLine("Bytes", formatBytes(snapshot.bytesTransferred))
            HistoryLine("Last run", formatTimestamp(snapshot.lastRunAtMs))
            HistoryLine("Last success", formatTimestamp(snapshot.lastSuccessfulAtMs))
            for (record in snapshot.executions) {
                HorizontalDivider()
                Text(
                    "${formatTimestamp(record.startedAtMs)} • ${record.status} • ${record.mode}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "${record.transferred} copied • ${record.skipped} skipped • " +
                        "${record.failed} failed • ${formatBytes(record.bytesTransferred)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (record.sources.isNotEmpty()) {
                    Text(
                        record.sources.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryLine(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun formatTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "never"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
}
