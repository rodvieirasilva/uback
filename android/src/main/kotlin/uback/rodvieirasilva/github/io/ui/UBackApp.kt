package uback.rodvieirasilva.github.io.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.backup.BackupRunner
import uback.rodvieirasilva.github.io.backup.SourceTreeBuilder
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import uback.rodvieirasilva.github.io.chat.telegram.TelegramConnectController
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.settings.SelfExports
import uback.rodvieirasilva.github.io.settings.AppState

private val Navy = Color(0xFF1B3A6B)
private val Teal = Color(0xFF1E8A6E)

private val LightColors = lightColorScheme(primary = Navy, secondary = Teal)
private val DarkColors = darkColorScheme(primary = Color(0xFF9DB8E8), secondary = Color(0xFF7FD6BC))

@Composable
fun UBackTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    // Material You: follow the wallpaper palette on Android 12+, brand colors before.
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

@Composable
fun UBackApp(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    runner: BackupRunner,
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onPickFolder: ((String?) -> Unit) -> Unit,
    versionLabel: String,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val progress by runner.progress.collectAsState()
    val stats by runner.stats.collectAsState()
    val estimating by runner.estimating.collectAsState()
    val message by runner.message.collectAsState()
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
                    runner = runner,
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
