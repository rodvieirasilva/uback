package uback.rodvieirasilva.github.io

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Single owner of WorkManager enqueue/cancel/status for the scheduled backup. */
object ScheduleWork {
    const val UNIQUE_NAME = "uback_scheduled_backup"
    const val RUN_NOW_NAME = "uback_scheduled_backup_now"

    private fun constraints(config: ScheduleConfig): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .setRequiresBatteryNotLow(true)
        .apply { if (config.chargingOnly) setRequiresCharging(true) }
        .build()

    fun enqueue(context: Context, config: ScheduleConfig) {
        val interval = config.intervalMinutes.coerceAtLeast(ScheduleConfig.MIN_INTERVAL_MINUTES)
        val flex = minOf(15L, interval / 3L).coerceAtLeast(1L)
        val request = PeriodicWorkRequestBuilder<BackupSchedulerWorker>(
            interval.toLong(),
            TimeUnit.MINUTES,
            flex,
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints(config))
            .setInitialDelay(5, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .addTag(UNIQUE_NAME)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
            request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
    }

    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<BackupSchedulerWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .build(),
            )
            .addTag(RUN_NOW_NAME)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            RUN_NOW_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Blocking snapshot of the automation state; call from a background dispatcher. */
    fun status(context: Context): Map<String, Any?> {
        val manager = WorkManager.getInstance(context)
        val periodic = runCatching { manager.getWorkInfosForUniqueWork(UNIQUE_NAME).get() }.getOrNull()
        val running = BackupSessionBus.isRunning.get()
        val info = periodic?.firstOrNull { it.state != WorkInfo.State.CANCELLED }
        return mapOf(
            "enabled" to (info != null && info.state == WorkInfo.State.ENQUEUED),
            "state" to (info?.state?.name?.lowercase() ?: "idle"),
            "running" to running,
            "waitingForConstraints" to (info?.state == WorkInfo.State.ENQUEUED && !running),
            "nextRunAtMs" to runCatching { info?.nextScheduleTimeMillis }.getOrNull(),
        )
    }
}
