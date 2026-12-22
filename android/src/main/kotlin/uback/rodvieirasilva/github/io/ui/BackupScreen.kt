package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import uback.rodvieirasilva.github.io.backup.BackupLimit
import uback.rodvieirasilva.github.io.backup.BackupController
import uback.rodvieirasilva.github.io.source.SourceNode
import uback.rodvieirasilva.github.io.source.SourcePresets
import uback.rodvieirasilva.github.io.formatBytes
import uback.rodvieirasilva.github.io.formatDuration
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.SavedSelection
import uback.rodvieirasilva.github.io.ui.components.ActionRow
import uback.rodvieirasilva.github.io.ui.components.EmptyState
import uback.rodvieirasilva.github.io.ui.components.ErrorText
import uback.rodvieirasilva.github.io.ui.components.InfoText
import uback.rodvieirasilva.github.io.ui.components.ScreenColumn
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import uback.rodvieirasilva.github.io.ui.components.StatRow
import uback.rodvieirasilva.github.io.ui.theme.UbackSpacing

/** A file that takes longer than this gets its own secondary progress bar. */
private const val PER_FILE_BAR_DELAY_MS = 5_000L

/** Two-pane on wide screens (tablets, foldables, landscape), one column otherwise. */
@Composable
fun BackupScreen(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    controller: BackupController,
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
    LaunchedEffect(Unit) { controller.refreshStats() }
    val allLeaves = remember(tree) { tree.flatMap { it.leafIds }.toSet() }
    // The shipped config may hide sources: never count or toggle invisible ones.
    val effectiveEnabled = remember(state.enabledSources, allLeaves) {
        state.enabledSources intersect allLeaves
    }
    val selectedCount = effectiveEnabled.sumOf { countOf(stats, it) }
    val selectedBytes = effectiveEnabled.sumOf { bytesOf(stats, it) }
    val scanning = progress["state"] == "running" && progress["stage"] == "scanning"
    // Scanning already shows the run controls (stop cancels discovery) but the
    // service has not claimed the run yet, so there is nothing to pause.
    val running = (progress["state"] as? String) in setOf("running", "paused") && !scanning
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
            onRefresh = { scope.launch { controller.refreshStats() } },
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
            scanning = scanning,
            running = running,
            progress = progress,
            message = message,
            onStart = { scope.launch { controller.start() } },
            onPause = { controller.pause() },
            onResume = { controller.resume() },
            onStop = { controller.stop() },
            onRetry = { scope.launch { controller.retryPending() } },
        )
        ProgressCard(progress)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(UbackSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(UbackSpacing.md),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.2f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(UbackSpacing.md),
                ) { sources() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(UbackSpacing.md),
                ) { controls() }
            }
        } else {
            ScreenColumn {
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
    SectionCard(
        title = "MEDIA SOURCES",
        subtitle = if (estimating) {
            "Estimating..."
        } else {
            "Selected: $selectedCount files • ${formatBytes(selectedBytes)}"
        },
        headerTrailing = {
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.testTag(TestKeys.REFRESH_ESTIMATE),
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh estimate")
            }
        },
    ) {
        if (tree.isEmpty()) {
            EmptyState("No sources in this configuration.")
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
        // Only offer the chat mix when the configuration declares chat sources.
        val hasChatSources = remember(tree) {
            tree.any { node ->
                node.leafIds.any { id ->
                    id.startsWith("whatsapp") || id.startsWith("telegram")
                }
            }
        }
        ActionRow {
            TextButton(
                onClick = { onApplyPreset(SourcePresets.GALLERY) },
                modifier = Modifier.testTag(TestKeys.PRESET_GALLERY),
            ) { Text("Gallery") }
            if (hasChatSources) {
                TextButton(
                    onClick = { onApplyPreset(SourcePresets.GALLERY_CHATS) },
                    modifier = Modifier.testTag(TestKeys.PRESET_GALLERY_CHATS),
                ) { Text("Gallery + chats") }
            }
            TextButton(
                onClick = onSelectAll,
                modifier = Modifier.testTag(TestKeys.PRESET_EVERYTHING),
            ) { Text("Everything") }
            // Saved selections are one tap away on the Backup page too.
            for (selection in state.savedSelections) {
                TextButton(
                    onClick = { onStateChange(state.copy(enabledSources = selection.sourceIds)) },
                    modifier = Modifier.testTag(TestKeys.selectionPreset(selection.id)),
                ) { Text(selection.name) }
            }
        }
        var savingSelection by remember { mutableStateOf(false) }
        OutlinedButton(
            onClick = { savingSelection = true },
            enabled = state.enabledSources.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestKeys.SAVE_SELECTION),
        ) { Text("Save current selection") }
        if (savingSelection) {
            SaveSelectionDialog(
                onDismiss = { savingSelection = false },
                onSave = { name ->
                    SavedSelection.create(name, state.enabledSources)?.let { created ->
                        onStateChange(
                            state.copy(
                                savedSelections = SavedSelection.upsert(
                                    state.savedSelections,
                                    created,
                                ),
                            ),
                        )
                    }
                    savingSelection = false
                },
            )
        }
    }
}

@Composable
private fun RunCard(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    scanning: Boolean,
    running: Boolean,
    progress: Map<String, Any?>,
    message: String?,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
) {
    SectionCard(title = "RUN") {
        ActionRow {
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
        ActionRow {
            FilterChip(
                selected = state.limitType == BackupLimit.TYPE_ALL,
                onClick = { onStateChange(state.copy(limitType = BackupLimit.TYPE_ALL)) },
                label = { Text(limitTypeLabel(BackupLimit.TYPE_ALL)) },
            )
            for (type in BackupLimit.types - BackupLimit.TYPE_ALL) {
                FilterChip(
                    selected = state.limitType == type,
                    onClick = { onStateChange(state.copy(limitType = type)) },
                    label = { Text(limitTypeLabel(type)) },
                )
            }
        }
        InfoText("Files and MB take the oldest items first; days keeps the most recent ones.")
        if (state.limitType != BackupLimit.TYPE_ALL) {
            OutlinedTextField(
                value = state.limitValue.toString(),
                onValueChange = { text ->
                    text.toIntOrNull()?.let { onStateChange(state.copy(limitValue = it)) }
                },
                singleLine = true,
                label = { Text("Limit") },
                suffix = { Text(BackupLimit.unit(state.limitType)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestKeys.LIMIT_VALUE),
            )
        }
        if (scanning) {
            // Discovery is already running: stop must be reachable, but pause
            // has nothing to act on until the service claims the run.
            ActionRow {
                OutlinedButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.testTag(TestKeys.PAUSE_RUN),
                ) { Text("Pause (scanning)") }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.testTag(TestKeys.STOP_RUN),
                ) { Text("Stop") }
            }
        } else if (running) {
            val paused = progress["state"] == "paused"
            ActionRow {
                OutlinedButton(
                    onClick = { if (paused) onResume() else onPause() },
                    modifier = Modifier.testTag(TestKeys.PAUSE_RUN),
                ) {
                    Text(if (paused) "Resume" else "Pause")
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.testTag(TestKeys.STOP_RUN),
                ) { Text("Stop") }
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
        message?.let { ErrorText(it) }
    }
}

@Composable
private fun PermissionCard(
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
) {
    SectionCard(title = "PERMISSIONS") {
        if (permissions["hasMedia"] != true) {
            InfoText("Media access is required to read the selected sources.")
            Button(onClick = onRequestPermissions) { Text("Grant media permissions") }
        }
        if (permissions["hasAllFiles"] != true) {
            InfoText("All files access lets UBack read WhatsApp, Telegram and Documents folders.")
            OutlinedButton(onClick = onOpenAllFiles) { Text("Open All files access") }
        }
        if (permissions["hasSnapshots"] != true) {
            InfoText("Contacts, SMS and call log access enables Device Snapshots.")
            OutlinedButton(onClick = onRequestPermissions) { Text("Grant snapshot permissions") }
        }
    }
}

@Composable
private fun ProgressCard(progress: Map<String, Any?>) {
    val state = progress["state"] as? String ?: "idle"
    if (state == "idle") return
    SectionCard(title = "PROGRESS") {
        Text(
            stateLabel(state, progress["stage"] as? String),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        val destination = progress["destination"] as? String ?: ""
        if (destination.isNotEmpty()) InfoText("Destination: $destination")
        val total = (progress["total"] as? Number)?.toInt() ?: 0
        val done = ((progress["transferred"] as? Number)?.toInt() ?: 0) +
            ((progress["skipped"] as? Number)?.toInt() ?: 0)
        if (total > 0) {
            LinearProgressIndicator(
                progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // The old app showed a second bar for the current file after 5 s.
        val fileElapsedMs = (progress["currentFileElapsedMs"] as? Number)?.toLong() ?: 0L
        val fileBytes = (progress["currentFileBytes"] as? Number)?.toLong() ?: 0L
        val fileTotal = (progress["currentFileTotalBytes"] as? Number)?.toLong() ?: 0L
        if (state == "running" && fileElapsedMs >= PER_FILE_BAR_DELAY_MS && fileTotal > 0L) {
            val fileFraction = (fileBytes.toFloat() / fileTotal).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { fileFraction },
                modifier = Modifier.fillMaxWidth(),
            )
            InfoText(
                "Current file: ${(fileFraction * 100).toInt()}% • " +
                    "${formatBytes(fileBytes)} / ${formatBytes(fileTotal)} • " +
                    formatDuration(fileElapsedMs),
            )
        }
        val elapsed = (progress["elapsedMs"] as? Number)?.toLong() ?: 0L
        val eta = (progress["etaMs"] as? Number)?.toLong() ?: -1L
        InfoText(
            "Elapsed ${formatDuration(elapsed)}" +
                if (eta >= 0 && state == "running") " • ETA ${formatDuration(eta)}" else "",
        )
        val bytesDone = (progress["bytesTransferred"] as? Number)?.toLong() ?: 0L
        if (state == "running" && elapsed > 0L && bytesDone > 0L) {
            InfoText("Speed: ${formatBytes(bytesDone * 1000L / elapsed)}/s")
        }
        StatRow("Total", "${progress["total"] ?: 0}")
        StatRow("Transferred", "${progress["transferred"] ?: 0}")
        StatRow("Skipped", "${progress["skipped"] ?: 0}")
        StatRow("Failed", "${progress["failed"] ?: 0}")
        StatRow("Remaining", "${progress["remaining"] ?: 0}")
        val current = progress["currentFile"] as? String ?: ""
        if (current.isNotEmpty()) {
            Text(
                current,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val errors = progress["errors"] as? List<*>
        if (!errors.isNullOrEmpty()) {
            var showAll by remember(errors.size) { mutableStateOf(false) }
            (if (showAll) errors else errors.take(3)).forEach { err ->
                val map = err as? Map<*, *> ?: return@forEach
                ErrorText("${map["fileName"]}: ${map["message"]}")
            }
            if (errors.size > 3) {
                TextButton(onClick = { showAll = !showAll }) {
                    Text(if (showAll) "Show less" else "View ${errors.size} errors")
                }
            }
        }
    }
}

/** Short chip labels that say which end of the library each limit keeps. */
internal fun limitTypeLabel(type: String): String = when (type) {
    BackupLimit.TYPE_FILES -> "Oldest files"
    BackupLimit.TYPE_MEGABYTES -> "Oldest MB"
    BackupLimit.TYPE_RECENT_DAYS -> "Recent days"
    else -> "All"
}

internal fun stateLabel(state: String, stage: String?): String = when (state) {
    "running" -> if (stage == "scanning") {
        "Scanning sources…"
    } else {
        "Backing up… ${stage ?: ""}".trim()
    }
    "paused" -> "Paused"
    "completed" -> "Completed"
    "cancelled" -> "Cancelled"
    "error" -> "Finished with errors"
    else -> state.replaceFirstChar { it.uppercase() }
}
