package uback.rodvieirasilva.github.io.backup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

object BackupSessionBus {
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val UI_EMIT_THROTTLE_MS = 80L
    @Volatile
    private var listener: ((Map<String, Any?>) -> Unit)? = null
    private val uiFlushScheduled = AtomicBoolean(false)
    @Volatile
    private var lastUiEmitAtMs = 0L

    private val flushUiRunnable = Runnable {
        uiFlushScheduled.set(false)
        lastUiEmitAtMs = SystemClock.elapsedRealtime()
        val cb = listener ?: return@Runnable
        cb(latestEvent)
    }

    @Volatile
    var latestEvent: Map<String, Any?> = idleState()
        private set

    @Volatile
    var pendingRequest: BackupJobRequest? = null

    val isRunning = AtomicBoolean(false)
    val cancelRequested = AtomicBoolean(false)
    val pauseRequested = AtomicBoolean(false)
    private val pauseLock = Object()

    /**
     * Items a run could not finish (failed, or still queued when it was
     * cancelled), kept for the "Retry" action. Survives until the next run.
     */
    private val pending = java.util.Collections.synchronizedList(mutableListOf<BackupItemPayload>())

    fun recordPendingItem(item: BackupItemPayload) {
        synchronized(pending) {
            if (pending.none { it.id == item.id && it.localPath == item.localPath }) pending.add(item)
        }
    }

    fun recordPendingItems(items: List<BackupItemPayload>) {
        items.forEach(::recordPendingItem)
    }

    fun pendingItems(): List<BackupItemPayload> = synchronized(pending) { pending.toList() }

    fun pendingCount(): Int = synchronized(pending) { pending.size }

    fun clearPendingItems() = synchronized(pending) { pending.clear() }

    /** Atomically claims the single backup slot; false when a backup is already active. */
    fun tryClaimRun(): Boolean = isRunning.compareAndSet(false, true)

    /** Releases a claimed slot when the run never reached the service. */
    fun releaseRun() {
        isRunning.set(false)
    }

    fun requestPause() {
        if (!isRunning.get() || cancelRequested.get()) return
        pauseRequested.set(true)
        val snap = latestEvent.toMutableMap()
        if (snap["state"] == "running") {
            snap["state"] = "paused"
            snap["stage"] = "paused"
            emit(snap)
        }
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    fun requestResume() {
        pauseRequested.set(false)
        val snap = latestEvent.toMutableMap()
        if (snap["state"] == "paused") {
            snap["state"] = "running"
            snap["stage"] = "resuming"
            emit(snap)
        }
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    fun requestCancel() {
        cancelRequested.set(true)
        pauseRequested.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    fun waitIfPaused(onEnterPaused: () -> Unit, onResumed: () -> Unit) {
        if (!pauseRequested.get()) return
        onEnterPaused()
        synchronized(pauseLock) {
            while (pauseRequested.get() && !cancelRequested.get()) {
                runCatching { pauseLock.wait(250L) }
            }
        }
        if (cancelRequested.get()) {
            throw InterruptedException("Backup cancelled while paused")
        }
        onResumed()
    }

    fun idleState(): Map<String, Any?> = mapOf(
        "state" to "idle",
        "stage" to "idle",
        "total" to 0,
        "transferred" to 0,
        "skipped" to 0,
        "failed" to 0,
        "remaining" to 0,
        "bytesTransferred" to 0L,
        "totalBytes" to 0L,
        "elapsedMs" to 0L,
        "etaMs" to -1L,
        "currentFile" to "",
        "currentFileBytes" to 0L,
        "currentFileTotalBytes" to 0L,
        "currentFileElapsedMs" to 0L,
        "errors" to emptyList<Map<String, String>>(),
    )

    fun setListener(cb: ((Map<String, Any?>) -> Unit)?) {
        listener = cb
        if (cb != null) {
            val snap = latestEvent
            mainHandler.post { cb(snap) }
        }
    }

    fun clearListenerIfMatches(expected: ((Map<String, Any?>) -> Unit)?) {
        if (expected == null || listener === expected) {
            listener = null
        }
    }

    /**
     * Coalesces high-frequency `"running"` progress emissions so Android's MainLooper
     * and Flutter's EventChannel never get flooded during fast hash checks or skips,
     * while delivering state transitions (`paused`, `completed`, `cancelled`, `error`) immediately.
     */
    fun emit(event: Map<String, Any?>) {
        val prevState = latestEvent["state"]
        latestEvent = event
        if (listener == null) return

        val newState = event["state"]
        val isStateTransition = newState != prevState || newState != "running"
        val now = SystemClock.elapsedRealtime()
        val elapsedSinceLast = now - lastUiEmitAtMs

        if (isStateTransition || elapsedSinceLast >= UI_EMIT_THROTTLE_MS) {
            mainHandler.removeCallbacks(flushUiRunnable)
            uiFlushScheduled.set(false)
            lastUiEmitAtMs = now
            mainHandler.post { listener?.invoke(latestEvent) }
        } else if (uiFlushScheduled.compareAndSet(false, true)) {
            val delayMs = (UI_EMIT_THROTTLE_MS - elapsedSinceLast).coerceIn(16L, UI_EMIT_THROTTLE_MS)
            mainHandler.postDelayed(flushUiRunnable, delayMs)
        }
    }

    fun reEmitLatest() {
        val cb = listener ?: return
        val snap = latestEvent
        mainHandler.post { cb(snap) }
    }
}
