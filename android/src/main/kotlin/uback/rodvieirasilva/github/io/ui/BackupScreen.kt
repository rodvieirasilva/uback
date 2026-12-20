package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import uback.rodvieirasilva.github.io.backup.BackupLimit
import uback.rodvieirasilva.github.io.backup.SourcePresets
import kotlinx.coroutines.launch
import uback.rodvieirasilva.github.io.backup.BackupRunner
import uback.rodvieirasilva.github.io.backup.SourceNode
import uback.rodvieirasilva.github.io.settings.AppState

/** Two-pane on wide screens (tablets, foldables, landscape), one column otherwise. */
@Composable
fun BackupScreen(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    runner: BackupRunner,
    tree: List<SourceNode>,
    stats: Map<String, Map<String, Any>>,
    estimating: Boolean,
    progress: Map<String, Any?>,
    message: String?,
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
    scope: CoroutineScope,
) {
    var expanded by remember { mutableStateOf(tree.map { it.id }.toSet()) }
    LaunchedEffect(Unit) { runner.refreshStats() }
    val allLeaves = remember(tree) { tree.flatMap { it.leafIds }.toSet() }
    // The shipped config may hide sources: never count or toggle invisible ones.
    val effectiveEnabled = remember(state.enabledSources, allLeaves) {
        state.enabledSources intersect allLeaves
    }
    val selectedCount = effectiveEnabled.sumOf { countOf(stats, it) }
    val selectedBytes = effectiveEnabled.sumOf { bytesOf(stats, it) }
    val running = (progress["state"] as? String) in setOf("running", "paused")
    val needsPermission = permissions["hasMedia"] != true || permissions["hasAllFiles"] != true

    val sources: @Composable () -> Unit = {
        if (needsPermission) {
            PermissionCard(
                permissions = permissions,
                onRequestPermissions = onRequestPermissions,
                onOpenAllFiles = onOpenAllFiles,
            )
        }
        SourcesCard(
            state = state.copy(enabledSources = effectiveEnabled),
            onStateChange = onStateChange,
            tree = tree,
            stats = stats,
            estimating = estimating,
            selectedCount = selectedCount,
            selectedBytes = selectedBytes,
            expanded = expanded,
            onToggleExpand = { id ->
                expanded = if (id in expanded) expanded - id else expanded + id
            },
            onRefresh = { scope.launch { runner.refreshStats() } },
            onSelectAll = { onStateChange(state.copy(enabledSources = allLeaves)) },
            onApplyPreset = { preset ->
                onStateChange(
                    state.copy(
                        enabledSources = SourcePresets.resolve(preset, allLeaves, effectiveEnabled),
                    ),
                )
            },
        )
    }
    val controls: @Composable () -> Unit = {
        RunCard(
            state = state,
            onStateChange = onStateChange,
            running = running,
            progress = progress,
            message = message,
            onStart = { scope.launch { runner.start() } },
            onPause = { runner.pause() },
            onResume = { runner.resume() },
            onStop = { runner.stop() },
        )
        ProgressCard(progress)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            Row(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.2f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { sources() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { controls() }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                sources()
                controls()
            }
        }
    }
}

@Composable
private fun SourcesCard(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    tree: List<SourceNode>,
    stats: Map<String, Map<String, Any>>,
    estimating: Boolean,
    selectedCount: Long,
    selectedBytes: Long,
    expanded: Set<String>,
    onToggleExpand: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectAll: () -> Unit,
    onApplyPreset: (String) -> Unit,
) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    SectionLabel("MEDIA SOURCES")
                }
                Text(
                    if (estimating) {
                        "Estimating..."
                    } else {
                        "Selected: $selectedCount files • ${formatBytes(selectedBytes)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh estimate")
                }
            }
            for (node in tree) {
                SourceNodeRow(
                    node = node,
                    enabled = state.enabledSources,
                    stats = stats,
                    expanded = expanded,
                    onToggle = { leaves, enable ->
                        onStateChange(
                            state.copy(
                                enabledSources = if (enable) {
                                    state.enabledSources + leaves
                                } else {
                                    state.enabledSources - leaves
                                },
                            ),
                        )
                    },
                    onExpand = onToggleExpand,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onApplyPreset(SourcePresets.GALLERY) }) { Text("Gallery") }
                TextButton(onClick = { onApplyPreset(SourcePresets.GALLERY_CHATS) }) {
                    Text("Gallery + chats")
                }
                TextButton(onClick = onSelectAll) { Text("Everything") }
            }
        }
    }
}

@Composable
private fun RunCard(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    running: Boolean,
    progress: Map<String, Any?>,
    message: String?,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("RUN")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.mode == "copy",
                    onClick = { onStateChange(state.copy(mode = "copy")) },
                    label = { Text("Copy") },
                )
                FilterChip(
                    selected = state.mode == "crop",
                    onClick = { onStateChange(state.copy(mode = "crop")) },
                    label = { Text("Crop") },
                    colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                )
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = state.limitType == BackupLimit.TYPE_ALL,
                    onClick = { onStateChange(state.copy(limitType = BackupLimit.TYPE_ALL)) },
                    label = { Text("All") },
                )
                for (type in BackupLimit.types - BackupLimit.TYPE_ALL) {
                    FilterChip(
                        selected = state.limitType == type,
                        onClick = { onStateChange(state.copy(limitType = type)) },
                        label = {
                            Text(
                                when (type) {
                                    BackupLimit.TYPE_FILES -> "Files"
                                    BackupLimit.TYPE_MEGABYTES -> "MB"
                                    else -> "Days"
                                },
                            )
                        },
                    )
                }
            }
            if (state.limitType != BackupLimit.TYPE_ALL) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = state.limitValue.toString(),
                        onValueChange = { text ->
                            text.toIntOrNull()?.let { onStateChange(state.copy(limitValue = it)) }
                        },
                        singleLine = true,
                        modifier = Modifier.width(120.dp),
                    )
                    Text(
                        BackupLimit.unit(state.limitType),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (running) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val paused = progress["state"] == "paused"
                    OutlinedButton(onClick = { if (paused) onResume() else onPause() }) {
                        Text(if (paused) "Resume" else "Pause")
                    }
                    OutlinedButton(onClick = onStop) { Text("Stop") }
                }
            } else {
                var confirmCrop by remember { mutableStateOf(false) }
                val crop = state.mode == "crop"
                Button(
                    onClick = { if (crop) confirmCrop = true else onStart() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (crop) {
                        androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        )
                    } else {
                        androidx.compose.material3.ButtonDefaults.buttonColors()
                    },
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (crop) "Start Crop Backup" else "Start Copy Backup")
                }
                if (confirmCrop) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { confirmCrop = false },
                        title = { Text("Start crop backup?") },
                        text = {
                            Text(
                                "Files are deleted from this phone only after the uploaded copy is " +
                                    "verified. Read-only sources (chat databases, contacts, SMS, " +
                                    "call logs) are never deleted.",
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { confirmCrop = false; onStart() },
                            ) { Text("Start crop") }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { confirmCrop = false },
                            ) { Text("Cancel") }
                        },
                    )
                }
            }
            message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun PermissionCard(
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("PERMISSIONS", style = MaterialTheme.typography.labelMedium)
            if (permissions["hasMedia"] != true) {
                Text("Media access is required to read the selected sources.")
                Button(onClick = onRequestPermissions) { Text("Grant media permissions") }
            }
            if (permissions["hasAllFiles"] != true) {
                Text("All files access lets UBack read WhatsApp, Telegram and Documents folders.")
                OutlinedButton(onClick = onOpenAllFiles) { Text("Open All files access") }
            }
            if (permissions["hasSnapshots"] != true) {
                Text("Contacts, SMS and call log access enables Device Snapshots.")
                OutlinedButton(onClick = onRequestPermissions) { Text("Grant snapshot permissions") }
            }
        }
    }
}

@Composable
private fun ProgressCard(progress: Map<String, Any?>) {
    val state = progress["state"] as? String ?: "idle"
    if (state == "idle") return
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stateLabel(state, progress["stage"] as? String),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val total = (progress["total"] as? Number)?.toInt() ?: 0
            val done = ((progress["transferred"] as? Number)?.toInt() ?: 0) +
                ((progress["skipped"] as? Number)?.toInt() ?: 0)
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val elapsed = (progress["elapsedMs"] as? Number)?.toLong() ?: 0L
            val eta = (progress["etaMs"] as? Number)?.toLong() ?: -1L
            Text(
                "Elapsed ${formatDuration(elapsed)}" +
                    if (eta >= 0 && state == "running") " • ETA ${formatDuration(eta)}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Counter("Total", progress["total"])
            Counter("Transferred", progress["transferred"])
            Counter("Skipped", progress["skipped"])
            Counter("Failed", progress["failed"])
            Counter("Remaining", progress["remaining"])
            val current = progress["currentFile"] as? String ?: ""
            if (current.isNotEmpty()) {
                Text(current, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            val errors = progress["errors"] as? List<*>
            errors?.take(3)?.forEach { err ->
                val map = err as? Map<*, *> ?: return@forEach
                Text(
                    "${map["fileName"]}: ${map["message"]}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun Counter(label: String, value: Any?) {
    Row {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text("${value ?: 0}", style = MaterialTheme.typography.bodySmall)
    }
}

private fun stateLabel(state: String, stage: String?): String = when (state) {
    "running" -> "Backing up… ${stage ?: ""}".trim()
    "paused" -> "Paused"
    "completed" -> "Completed"
    "cancelled" -> "Cancelled"
    "error" -> "Finished with errors"
    else -> state.replaceFirstChar { it.uppercase() }
}

@Composable
private fun SourceNodeRow(
    node: SourceNode,
    enabled: Set<String>,
    stats: Map<String, Map<String, Any>>,
    expanded: Set<String>,
    onToggle: (Set<String>, Boolean) -> Unit,
    onExpand: (String) -> Unit,
    depth: Int = 0,
) {
    val leaves = node.leafIds
    val selected = leaves.count { it in enabled }
    val checkState = when {
        selected == 0 -> ToggleableState.Off
        selected == leaves.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    val open = node.id in expanded
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = (depth * 12).dp),
        ) {
            if (node.isLeaf) {
                Spacer(Modifier.width(40.dp))
            } else {
                IconButton(onClick = { onExpand(node.id) }) {
                    Icon(
                        if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (open) {
                            "Collapse ${node.label}"
                        } else {
                            "Expand ${node.label}"
                        },
                    )
                }
            }
            TriStateCheckbox(
                state = checkState,
                onClick = { onToggle(leaves, checkState != ToggleableState.On) },
                modifier = Modifier.semantics { contentDescription = node.label },
            )
            Column(Modifier.weight(1f)) {
                Text(node.label, style = MaterialTheme.typography.bodyMedium)
                val files = countOf(stats, leaves)
                if (files > 0) {
                    Text(
                        "$files ${if (files == 1L) "file" else "files"} • " +
                            formatBytes(bytesOf(stats, leaves)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (open) {
            for (child in node.children) {
                SourceNodeRow(
                    node = child,
                    enabled = enabled,
                    stats = stats,
                    expanded = expanded,
                    onToggle = onToggle,
                    onExpand = onExpand,
                    depth = depth + 1,
                )
            }
        }
    }
}

private fun countOf(stats: Map<String, Map<String, Any>>, leaf: String): Long =
    (stats[leaf]?.get("count") as? Number)?.toLong() ?: 0L

private fun countOf(stats: Map<String, Map<String, Any>>, leaves: Set<String>): Long =
    leaves.sumOf { countOf(stats, it) }

private fun bytesOf(stats: Map<String, Map<String, Any>>, leaf: String): Long =
    (stats[leaf]?.get("totalBytes") as? Number)?.toLong() ?: 0L

private fun bytesOf(stats: Map<String, Map<String, Any>>, leaves: Set<String>): Long =
    leaves.sumOf { bytesOf(stats, it) }

fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> "%dh %02dm".format(hours, minutes)
        minutes > 0 -> "%dm %02ds".format(minutes, seconds)
        else -> "${seconds}s"
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
