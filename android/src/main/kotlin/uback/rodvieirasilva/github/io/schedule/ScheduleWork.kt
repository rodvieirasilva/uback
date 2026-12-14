package uback.rodvieirasilva.github.io.schedule

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import uback.rodvieirasilva.github.io.backup.BackupSessionBus

/** Owns WorkManager scheduling for every configured backup window. */
object ScheduleWork {
    const val TAG = "uback_scheduled_backup"
    const val RUN_NOW_NAME = "uback_scheduled_backup_now"
    const val GALLERY_UNIQUE_NAME = "uback_gallery_sync"
    const val KEY_SCHEDULE_ID = "scheduleId"
    const val KEY_RUN_AT_MS = "runAtMs"

    /** Marks a one-off "Run now" so the worker does not reschedule the entry. */
    const val KEY_RUN_NOW = "runNow"
    const val NOW_ID = "now"
    const val GALLERY_ID = "gallery"
    private const val GALLERY_INTERVAL_HOURS = 6L

    private fun constraints(config: ScheduleConfig): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .setRequiresBatteryNotLow(true)
        .apply { if (config.chargingOnly) setRequiresCharging(true) }
        .build()

    /** Cancels pending work and enqueues the next occurrence of every enabled window. */
    fun enqueue(context: Context, config: ScheduleConfig) {
        val manager = WorkManager.getInstance(context)
        // Never cancel the work that is currently driving a running backup.
        if (!BackupSessionBus.isRunning.get()) {
            manager.cancelAllWorkByTag(TAG)
        }
        enqueueGallery(context, config)
        if (!config.enabled) return
        for (entry in config.schedules.filter { it.enabled }) {
            enqueueNext(context, config, entry)
        }
    }

    /** Gallery mirroring runs on its own fixed periodic schedule (every 6 hours). */
    private fun enqueueGallery(context: Context, config: ScheduleConfig) {
        val manager = WorkManager.getInstance(context)
        if (!config.galleryAutoSync) {
            manager.cancelUniqueWork(GALLERY_UNIQUE_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackupSchedulerWorker>(
            GALLERY_INTERVAL_HOURS,
            TimeUnit.HOURS,
            15,
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints(config))
            .setInitialDelay(2, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_SCHEDULE_ID to GALLERY_ID))
            .build()
        manager.enqueueUniquePeriodicWork(
            GALLERY_UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
            request,
        )
    }

    fun cancel(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.cancelAllWorkByTag(TAG)
        manager.cancelUniqueWork(GALLERY_UNIQUE_NAME)
    }

    fun enqueueNext(context: Context, config: ScheduleConfig, entry: ScheduleEntry) {
        val now = System.currentTimeMillis()
        val runAt = nextOccurrence(entry, now)
        if (runAt <= now) return
        val request = OneTimeWorkRequestBuilder<BackupSchedulerWorker>()
            .setConstraints(constraints(config))
            .setInitialDelay(runAt - now, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    KEY_SCHEDULE_ID to entry.id,
                    KEY_RUN_AT_MS to runAt,
                ),
            )
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueue(request)
    }

    fun runNow(context: Context, scheduleId: String = NOW_ID) {
        val request = OneTimeWorkRequestBuilder<BackupSchedulerWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .build(),
            )
            .setInputData(
                workDataOf(
                    KEY_SCHEDULE_ID to scheduleId,
                    KEY_RUN_NOW to true,
                ),
            )
            .addTag(RUN_NOW_NAME)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            if (scheduleId == NOW_ID) RUN_NOW_NAME else "$RUN_NOW_NAME-$scheduleId",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Next epoch millis matching the entry's weekdays + hour:minute, or 0 when invalid. */
    fun nextOccurrence(
        entry: ScheduleEntry,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        if (entry.days.isEmpty()) return 0L
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        for (offset in 0..7) {
            val day = now.toLocalDate().plusDays(offset.toLong())
            if (day.dayOfWeek.value !in entry.days) continue
            val candidate = day
                .atTime(entry.hour, entry.minute)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
            if (candidate > nowMs) return candidate
        }
        return 0L
    }

    /** Blocking snapshot of the automation state; call from a background dispatcher. */
    fun status(context: Context): Map<String, Any?> {
        val config = ScheduleConfigStore.load(context)
        val now = System.currentTimeMillis()
        val next = config?.schedules
            ?.filter { it.enabled }
            ?.map { nextOccurrence(it, now) }
            ?.filter { it > 0L }
            ?.minOrNull() ?: 0L
        val infos = runCatching {
            WorkManager.getInstance(context).getWorkInfosByTag(TAG).get()
        }.getOrNull().orEmpty()
        val waiting = infos.any { it.state == WorkInfo.State.ENQUEUED }
        return mapOf(
            "enabled" to (config?.enabled == true && waiting),
            "state" to when {
                BackupSessionBus.isRunning.get() -> "running"
                waiting -> "enqueued"
                else -> "idle"
            },
            "running" to BackupSessionBus.isRunning.get(),
            "waitingForConstraints" to waiting,
            "nextRunAtMs" to next,
            "scheduleCount" to (config?.schedules?.size ?: 0),
        )
    }
}
