package uback.rodvieirasilva.github.io.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import uback.rodvieirasilva.github.io.MainActivity

/** Minimal silent notification used while the scheduler worker owns a foreground slot. */
object ScheduleNotifications {
    private const val CHANNEL_ID = "uback_automation_channel"
    private const val NOTIFICATION_ID = 4203

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Scheduled backups",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Runs UBack backups automatically in the background"
                setShowBadge(false)
            },
        )
    }

    fun foregroundInfo(context: Context): ForegroundInfo {
        ensureChannel(context)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("UBack • Scheduled backup")
            .setContentText("Preparing the next backup run…")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    /** Transient failure: WorkManager backs off, the user just gets a heads-up. */
    fun notifyRetry(context: Context) = post(
        context,
        id = 4204,
        title = "Scheduled backup will retry",
        text = "Waiting for a stable connection to the destination.",
    )

    /** Permanent failure: the schedule was disabled until the user reconfigures it. */
    fun notifyReconfigure(context: Context) = post(
        context,
        id = 4205,
        title = "Reconfigure automation",
        text = "Open UBack and enable scheduled backups again.",
    )

    private fun post(context: Context, id: Int, title: String, text: String) = runCatching {
        ensureChannel(context)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(id, notification)
    }
}
