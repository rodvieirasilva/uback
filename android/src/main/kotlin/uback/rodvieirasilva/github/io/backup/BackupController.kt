package uback.rodvieirasilva.github.io.backup

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import uback.rodvieirasilva.github.io.backup.BackupForegroundService
import uback.rodvieirasilva.github.io.model.BackupItemPayload
import uback.rodvieirasilva.github.io.model.BackupJobRequest
import uback.rodvieirasilva.github.io.backup.BackupSessionBus
import uback.rodvieirasilva.github.io.model.DiscoveredMediaItem
import uback.rodvieirasilva.github.io.discovery.MediaDiscovery
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.transfer.destinationType
import uback.rodvieirasilva.github.io.settings.AppState
import uback.rodvieirasilva.github.io.settings.DeviceFolder
import uback.rodvieirasilva.github.io.settings.SelfExports

/**
 * Native replacement for the old Dart BackupController: estimates source
 * stats, discovers items and drives [BackupForegroundService].
 */
class BackupController(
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

    /**
     * Starts the destination chain on a process-wide scope (a rotation must not
     * stop it after the first destination) and returns immediately.
     */
    fun start(): Boolean {
        if (BackupSessionBus.isRunning.get() || !chainInFlight.compareAndSet(false, true)) {
            message.value = "A backup is already running"
            return false
        }
        launchChain { runChain() }
        return true
    }

    /**
     * Re-runs the items a previous run could not finish (failed, or still
     * queued when it was cancelled) against every enabled destination.
     */
    fun retryPending(): Boolean {
        val pending = BackupSessionBus.pendingItems()
        if (pending.isEmpty()) {
            message.value = "Nothing to retry"
            return false
        }
        if (BackupSessionBus.isRunning.get() || !chainInFlight.compareAndSet(false, true)) {
            message.value = "A backup is already running"
            return false
        }
        launchChain { runChain(payloads = pending) }
        return true
    }

    /**
     * Runs [block] on the process-wide scope and remembers the job so [stop]
     * can cancel discovery before the foreground service claims the run.
     */
    private fun launchChain(block: suspend () -> Unit) {
        // LAZY registers the job before it can finish and clear itself.
        val job = chainScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                releaseChainJob(coroutineContext[Job])
            }
        }
        synchronized(chainLock) { chainJob = job }
        job.start()
    }

    /** Clears the slot only when [job] is still the registered chain. */
    private fun releaseChainJob(job: Job?) {
        synchronized(chainLock) {
            if (chainJob === job) {
                chainJob = null
                chainInFlight.set(false)
            }
        }
    }

    /**
     * Discovers the selected sources once and runs the foreground service for
     * every enabled destination, in order. Only the last destination finalises
     * local state (delta watermarks, snapshot cleanup, crop deletion), so the
     * same files reach all of them. With [payloads], a retry runs exactly those
     * items instead of a fresh discovery.
     */
    private suspend fun runChain(payloads: List<BackupItemPayload>? = null) = withContext(Dispatchers.IO) {
        val state = prefs.load()
        val destinations = state.enabledDestinations
        if (destinations.isEmpty()) {
            message.value = "Set the destination first"
            return@withContext
        }
        val items: List<BackupItemPayload> = if (payloads != null) {
            payloads
        } else {
            // Show progress right away: discovery can take a while on a full
            // gallery. This does not claim the run slot; the service replaces
            // the event with its own once it starts.
            BackupSessionBus.emit(BackupSessionBus.idleState() + scanningProgress())
            try {
                discoverItems(state)
            } catch (t: Throwable) {
                // A cancel already showed the cancelled state in stop(); never
                // overwrite a newer run's progress with an idle event.
                if (t is CancellationException) throw t
                BackupSessionBus.emit(BackupSessionBus.idleState())
                throw t
            }
        }
        if (items.isEmpty()) {
            if (payloads == null) BackupSessionBus.emit(BackupSessionBus.idleState())
            message.value = "Nothing selected to back up"
            return@withContext
        }
        // This run supersedes the previous retry list; new failures refill it.
        BackupSessionBus.clearPendingItems()
        message.value = null
        var failedEarlier = false
        for ((index, dest) in destinations.withIndex()) {
            // A cancel from the previous destination stops the chain.
            if (index > 0 && BackupSessionBus.cancelRequested.get()) break
            val lastDestination = index == destinations.lastIndex
            // Finalise (crop delete, delta commit, snapshot cleanup) only when
            // every destination succeeded: a failed one must be retried with
            // the same files still available.
            val finalPass = lastDestination && !failedEarlier
            val destType = destinationType(dest.type)
            val label = if (destinations.size > 1) {
                "${dest.name} (${index + 1}/${destinations.size})"
            } else {
                dest.name
            }
            BackupSessionBus.pendingRequest = BackupJobRequest(
                smbConfig = destType.smbConfig(dest),
                // Crop deletion only runs on the final destination.
                mode = if (finalPass) state.mode else "copy",
                deviceFolder = deviceFolder(state),
                items = items,
                destinationType = destType.id,
                s3Config = destType.s3Config(dest),
                smbParallelEnabled = dest.parallel,
                trigger = "manual",
                retention = state.retention,
                retentionOverrides = SnapshotRetention.overrides(state.customFolders.map { it.toSpec() }),
                holdLocalState = !finalPass,
                destinationLabel = label,
                notifyCompletion = lastDestination,
            )
            ContextCompat.startForegroundService(
                context,
                Intent(context, BackupForegroundService::class.java).apply {
                    action = BackupForegroundService.ACTION_START
                },
            )
            awaitRunFinished()
            when (BackupSessionBus.latestEvent["state"]) {
                "cancelled" -> break
                "error" -> failedEarlier = true
            }
        }
        if (failedEarlier) {
            message.value = "Some destinations failed; files are kept for the next run"
        }
    }

    /** Discovers the enabled sources and applies the run limit. */
    private suspend fun discoverItems(state: AppState): List<BackupItemPayload> {
        SelfExports.writeConfig(context, state)
        val limit = BackupLimit.from(state.limitType, state.limitValue)
        return BackupPlanner.plan(
            MediaDiscovery.discover(
                context = context,
                enabledSources = enabledSources(state),
                customFolders = state.customFolders.map { it.toSpec() } + SelfExports.specs(context),
                perSourceLimit = limit?.maxFiles,
                whatsappKey = state.whatsappKey.ifBlank { null },
            ),
            limit,
        ).map { it.toPayload() }
    }

    /**
     * Waits for the service to claim the run slot and then release it. The
     * claim wait is bounded: a service that never starts must not hang the UI.
     */
    private suspend fun awaitRunFinished() {
        val claimed = withTimeoutOrNull(CLAIM_TIMEOUT_MS) {
            while (!BackupSessionBus.isRunning.get()) delay(POLL_MS)
            true
        } ?: false
        if (!claimed) {
            // The service never claimed the run: do not leave the scanning
            // event on screen forever.
            if (BackupSessionBus.latestEvent["stage"] == "scanning") {
                BackupSessionBus.emit(BackupSessionBus.idleState())
            }
            return
        }
        while (BackupSessionBus.isRunning.get()) delay(POLL_MS)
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
        if (BackupSessionBus.isRunning.get()) {
            BackupSessionBus.requestCancel()
            sendAction(BackupForegroundService.ACTION_STOP)
            return
        }
        // Scanning has not reached the service yet: cancelling the chain job is
        // the only way to stop discovery, and it frees the run slot.
        val job = synchronized(chainLock) {
            chainJob.also {
                chainJob = null
                chainInFlight.set(false)
            }
        }
        if (job == null && BackupSessionBus.latestEvent["stage"] != "scanning") return
        job?.cancel()
        if (BackupSessionBus.isRunning.get()) {
            // The service claimed the run while discovery was finishing.
            BackupSessionBus.requestCancel()
            sendAction(BackupForegroundService.ACTION_STOP)
        } else {
            BackupSessionBus.emit(cancelledProgress())
        }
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

    private companion object {
        const val CLAIM_TIMEOUT_MS = 30_000L
        const val POLL_MS = 100L

        /** Outlives any one screen, so the destination chain keeps going. */
        val chainScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val chainInFlight = AtomicBoolean(false)

        /** Guards the [chainJob] hand-off between a finishing chain and [stop]. */
        val chainLock = Any()

        @Volatile
        var chainJob: Job? = null
    }
}

/**
 * Fields that turn an idle snapshot into the pre-discovery progress event.
 * Kept separate from the bus so it can be unit tested without Android.
 */
internal fun scanningProgress(): Map<String, Any?> = mapOf(
    "state" to "running",
    "stage" to "scanning",
    "currentFile" to "",
    "destination" to "Preparing",
)

/** The event shown after cancelling discovery, before any service ran. */
internal fun cancelledProgress(): Map<String, Any?> = mapOf(
    "state" to "cancelled",
    "stage" to "cancelled",
    "currentFile" to "",
    "destination" to "",
)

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
