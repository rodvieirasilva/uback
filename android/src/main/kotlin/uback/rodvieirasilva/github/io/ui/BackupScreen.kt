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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import uback.rodvieirasilva.github.io.backup.BackupLimit
import uback.rodvieirasilva.github.io.backup.BackupRunner
import uback.rodvieirasilva.github.io.backup.SourceNode
import uback.rodvieirasilva.github.io.backup.SourcePresets
import uback.rodvieirasilva.github.io.formatBytes
import uback.rodvieirasilva.github.io.formatDuration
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
    // Expansion is part of the persisted session state; until the user
    // customises it, top-level groups start expanded.
    val defaultExpanded = remember(tree) { tree.map { it.id }.toSet() }
    val expanded = state.expandedSources ?: defaultExpanded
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
                onStateChange(
                    state.copy(
                        expandedSources = if (id in expanded) expanded - id else expanded + id,
                    ),
                )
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
            onRetry = { scope.launch { runner.retryPending() } },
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
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(TestKeys.SOURCES_SELECTED),
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag(TestKeys.REFRESH_ESTIMATE),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh estimate")
                }
            }
            if (tree.isEmpty()) {
                Text(
                    "No sources in this configuration.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SourceTreeView(
                tree = tree,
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
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(
                    onClick = { onApplyPreset(SourcePresets.GALLERY) },
                    modifier = Modifier.testTag(TestKeys.PRESET_GALLERY),
                ) { Text("Gallery") }
                TextButton(
                    onClick = { onApplyPreset(SourcePresets.GALLERY_CHATS) },
                    modifier = Modifier.testTag(TestKeys.PRESET_GALLERY_CHATS),
                ) { Text("Gallery + chats") }
                TextButton(
                    onClick = onSelectAll,
                    modifier = Modifier.testTag(TestKeys.PRESET_EVERYTHING),
                ) { Text("Everything") }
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
    onRetry: () -> Unit,
) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("RUN")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.mode == "copy",
                    onClick = { onStateChange(state.copy(mode = "copy")) },
                    label = { Text("Copy") },
                    modifier = Modifier.testTag(TestKeys.MODE_COPY),
                )
                FilterChip(
                    selected = state.mode == "crop",
                    onClick = { onStateChange(state.copy(mode = "crop")) },
                    label = { Text("Crop") },
                    modifier = Modifier.testTag(TestKeys.MODE_CROP),
                    colors = FilterChipDefaults.filterChipColors(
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
                        modifier = Modifier
                            .width(120.dp)
                            .testTag(TestKeys.LIMIT_VALUE),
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestKeys.START_RUN),
                    colors = if (crop) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (crop) "Start Crop Backup" else "Start Copy Backup")
                }
                if (confirmCrop) {
                    AlertDialog(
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
                            TextButton(onClick = { confirmCrop = false; onStart() }) {
                                Text("Start crop")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmCrop = false }) { Text("Cancel") }
                        },
                    )
                }
            }
            val retryable = (progress["retryable"] as? Number)?.toInt() ?: 0
            if (retryable > 0 && !running) {
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag(TestKeys.RETRY_ERRORS),
                ) { Text("Retry $retryable item(s)") }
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
            SectionLabel("PERMISSIONS")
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
            val destination = progress["destination"] as? String ?: ""
            if (destination.isNotEmpty()) {
                Text(
                    "Destination: $destination",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
