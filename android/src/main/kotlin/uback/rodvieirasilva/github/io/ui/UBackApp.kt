package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.backup.BackupController
import uback.rodvieirasilva.github.io.source.SourceTreeBuilder
import uback.rodvieirasilva.github.io.chat.telegram.TelegramConnectController
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.SelfExports
import uback.rodvieirasilva.github.io.ui.theme.UbackTheme

@Composable
fun UBackApp(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    controller: BackupController,
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onPickFolder: ((String?) -> Unit) -> Unit,
    versionLabel: String,
) {
    UbackTheme {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        val progress by controller.progress.collectAsState()
        val stats by controller.stats.collectAsState()
        val estimating by controller.estimating.collectAsState()
        val message by controller.message.collectAsState()
        val context = LocalContext.current
        val prefs = remember { AppPreferences(context) }
        val scheduleController = remember { ScheduleController(context, prefs) }
        val telegramController = remember { TelegramConnectController(context, prefs) }
        LaunchedEffect(Unit) { scheduleController.refresh() }
        val availableIds = remember(prefs) { prefs.availableSourceIds() }
        val tree = remember(state.customFolders, availableIds) {
            SourceTreeBuilder.build(
                SourceCatalog.sources.filter { availableIds == null || it.id in availableIds } +
                    state.customFolders.map { folder ->
                        SourceCatalog.SourceSpec(
                            id = folder.id,
                            remoteSubpath = "custom/${folder.slug}",
                            displayName = folder.displayName,
                            scanRoots = listOf(folder.relativePath),
                        )
                    },
            )
        }

        Scaffold(
            bottomBar = {
                NavigationBar {
                    // The label already names the item: a description on the icon
                    // would make TalkBack announce each tab twice.
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Filled.Backup, contentDescription = null) },
                        label = { Text("Backup") },
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Filled.History, contentDescription = null) },
                        label = { Text("Logs") },
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        label = { Text("Settings") },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding)) {
                when (tab) {
                    0 -> BackupScreen(
                        state = state,
                        onStateChange = onStateChange,
                        controller = controller,
                        tree = tree,
                        stats = stats,
                        estimating = estimating,
                        progress = progress,
                        message = message,
                        permissions = permissions,
                        onRequestPermissions = onRequestPermissions,
                        onOpenAllFiles = onOpenAllFiles,
                        scope = scope,
                    )

                    1 -> LogsScreen()

                    else -> SettingsScreen(
                        state = state,
                        onStateChange = onStateChange,
                        permissions = permissions,
                        onRequestPermissions = onRequestPermissions,
                        onOpenAllFiles = onOpenAllFiles,
                        onPickFolder = onPickFolder,
                        versionLabel = versionLabel,
                        scheduleController = scheduleController,
                        telegramController = telegramController,
                        scope = scope,
                        availableSourceIds = tree.flatMap { it.leafIds }.toSet(),
                    )
                }
            }
        }
    }
}
