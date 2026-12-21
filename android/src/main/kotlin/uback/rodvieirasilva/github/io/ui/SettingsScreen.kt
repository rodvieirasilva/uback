package uback.rodvieirasilva.github.io.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CoroutineScope
import uback.rodvieirasilva.github.io.chat.telegram.TelegramConnectController
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.ui.components.InfoText
import uback.rodvieirasilva.github.io.ui.components.ScreenColumn

/**
 * Settings, grouped by topic: device identity, gallery, connection gates,
 * destinations, sources, chats, automation, selections, configuration and
 * permissions.
 */
@Composable
fun SettingsScreen(
    state: AppState,
    onStateChange: (AppState) -> Unit,
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onPickFolder: ((String?) -> Unit) -> Unit,
    versionLabel: String,
    scheduleController: ScheduleController,
    telegramController: TelegramConnectController,
    scope: CoroutineScope,
    availableSourceIds: Set<String>,
) {
    // Only offer the integrations this build actually declares.
    val hasTelegram = SourceTreeConfig.hasFamily(availableSourceIds, "telegram")
    val hasWhatsapp = SourceTreeConfig.hasFamily(availableSourceIds, "whatsapp") ||
        SourceTreeConfig.hasFamily(availableSourceIds, "whatsapp_business")
    val schedules by scheduleController.schedules.collectAsState()
    val referencedSelectionIds = schedules.map { it.selectionId }.filter { it.isNotBlank() }.toSet()

    ScreenColumn {
        DeviceCard(
            deviceFolder = state.deviceFolder,
            onChange = { onStateChange(state.copy(deviceFolder = it)) },
        )

        GalleryCard(scheduleController)

        ConnectionCard(scheduleController)

        DestinationsCard(
            destinations = state.destinations,
            onChange = { onStateChange(state.copy(destinations = it)) },
        )

        RetentionCard(
            retention = state.retention,
            onChange = { onStateChange(state.copy(retention = it)) },
            availableSourceIds = availableSourceIds,
        )

        SourcesCard(
            folders = state.customFolders,
            enabledSources = state.enabledSources,
            onPickFolder = onPickFolder,
            onChange = { folders, enabled ->
                onStateChange(state.copy(customFolders = folders, enabledSources = enabled))
            },
        )

        if (hasWhatsapp || hasTelegram) {
            ChatsCard(
                hasWhatsapp = hasWhatsapp,
                hasTelegram = hasTelegram,
                whatsappKey = state.whatsappKey,
                onWhatsappKeyChange = { onStateChange(state.copy(whatsappKey = it)) },
                telegramController = telegramController,
                scope = scope,
            )
        }

        AutomationCard(
            scheduleController = scheduleController,
            selections = state.savedSelections,
            scope = scope,
        )

        SelectionsCard(
            selections = state.savedSelections,
            enabledSources = state.enabledSources,
            referencedSelectionIds = referencedSelectionIds,
            onChange = { onStateChange(state.copy(savedSelections = it)) },
            onApply = { onStateChange(state.copy(enabledSources = it)) },
        )

        ConfigurationCard(state = state, onStateChange = onStateChange)

        PermissionsCard(
            permissions = permissions,
            onRequestPermissions = onRequestPermissions,
            onOpenAllFiles = onOpenAllFiles,
        )

        InfoText("UBack $versionLabel")
    }
}
