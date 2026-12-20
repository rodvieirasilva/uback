package uback.rodvieirasilva.github.io.backup

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.backup.BackupForegroundService
import uback.rodvieirasilva.github.io.backup.BackupItemPayload
import uback.rodvieirasilva.github.io.backup.BackupJobRequest
import uback.rodvieirasilva.github.io.backup.BackupSessionBus
import uback.rodvieirasilva.github.io.discovery.DiscoveredMediaItem
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.discovery.MediaDiscovery
import uback.rodvieirasilva.github.io.discovery.SourceTreeConfig
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.transfer.destinationType
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.DeviceFolder
import uback.rodvieirasilva.github.io.settings.SelfExports

/**
 * Native replacement for the old Dart BackupController: estimates source
 * stats, discovers items and drives [BackupForegroundService].
 */
class BackupRunner(
    private val context: Context,
    private val prefs: AppPreferences,
) {
    private val listener: (Map<String, Any?>) -> Unit = { progress.value = it }

    val progress = MutableStateFlow(BackupSessionBus.latestEvent)
    val stats = MutableStateFlow<Map<String, Map<String, Any>>>(emptyMap())
    val estimating = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    init {
        BackupSessionBus.setListener(listener)
        progress.value = BackupSessionBus.latestEvent
    }

    fun dispose() = BackupSessionBus.clearListenerIfMatches(listener)

    suspend fun refreshStats() {
        if (estimating.value) return
        estimating.value = true
        try {
            val state = prefs.load()
            val key = state.whatsappKey.ifBlank { null }
            val folders = state.customFolders.map { it.toSpec() } + SelfExports.specs(context)
            stats.value = withContext(Dispatchers.IO) {
                MediaDiscovery.getSourceStats(context, folders, key)
            }
        } finally {
            estimating.value = false
        }
    }

    /** Discovers the selected sources and starts the foreground service. */
    suspend fun start(): Boolean = withContext(Dispatchers.IO) {
        if (BackupSessionBus.isRunning.get()) {
            message.value = "A backup is already running"
            return@withContext false
        }
        val state = prefs.load()
        if (state.destination.host.isBlank() || state.destination.share.isBlank()) {
            message.value = "Set the destination first"
            return@withContext false
        }
        SelfExports.writeConfig(context, state)
        val limit = BackupLimit.from(state.limitType, state.limitValue)
        val items = BackupPlanner.plan(
            MediaDiscovery.discover(
                context = context,
                enabledSources = enabledSources(state),
                customFolders = state.customFolders.map { it.toSpec() } + SelfExports.specs(context),
                perSourceLimit = limit?.maxFiles,
                whatsappKey = state.whatsappKey.ifBlank { null },
            ),
            limit,
        )
        if (items.isEmpty()) {
            message.value = "Nothing selected to back up"
            return@withContext false
        }
        val dest = state.destination
        val destType = destinationType(dest.type)
        BackupSessionBus.pendingRequest = BackupJobRequest(
            smbConfig = destType.smbConfig(dest),
            mode = state.mode,
            deviceFolder = deviceFolder(state),
            items = items.map { it.toPayload() },
            destinationType = destType.id,
            s3Config = destType.s3Config(dest),
            smbParallelEnabled = dest.parallel,
            trigger = "manual",
        )
        ContextCompat.startForegroundService(
            context,
            Intent(context, BackupForegroundService::class.java).apply {
                action = BackupForegroundService.ACTION_START
            },
        )
        message.value = null
        true
    }

    fun pause() {
        BackupSessionBus.requestPause()
        sendAction(BackupForegroundService.ACTION_PAUSE)
    }

    fun resume() {
        BackupSessionBus.requestResume()
        sendAction(BackupForegroundService.ACTION_RESUME)
    }

    fun stop() {
        BackupSessionBus.requestCancel()
        sendAction(BackupForegroundService.ACTION_STOP)
    }

    fun deviceFolder(state: AppState): String =
        DeviceFolder.resolve(state, MediaDiscovery.getDeviceName(context))

    /** Enabled ids restricted to the sources the shipped config declares. */
    fun enabledSources(state: AppState): Set<String> {
        val available = prefs.availableSourceIds() ?: return state.enabledSources
        return state.enabledSources intersect available
    }

    private fun sendAction(action: String) {
        runCatching {
            context.startService(
                Intent(context, BackupForegroundService::class.java).apply { this.action = action },
            )
        }
    }
}

private fun DiscoveredMediaItem.toPayload() = BackupItemPayload(
    id = id,
    contentUri = contentUri,
    fileName = fileName,
    localPath = localPath,
    sourceFolder = sourceFolder,
    sizeBytes = sizeBytes,
    createdAtMs = createdAtMs,
    isSnapshot = isSnapshot,
    isReadOnly = isReadOnly,
    deltaScope = deltaScope,
    deltaMaxRowId = deltaMaxRowId,
    remoteDirRel = remoteDirRel,
)
