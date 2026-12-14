package uback.rodvieirasilva.github.io.backup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import uback.rodvieirasilva.github.io.MainActivity

/** Foreground/backup notifications, extracted from [BackupForegroundService]. */
object BackupNotifications {
    private const val CHANNEL_ID = "uback_backup_channel"
    const val NOTIFICATION_ID = 4201
    private const val COMPLETION_NOTIFICATION_ID = 4202

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "UBack Backup Progress",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows verified SMB backup progress"
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun pauseResumePendingIntent(context: Context, isPaused: Boolean): PendingIntent {
        val intent = Intent(context, BackupForegroundService::class.java).apply {
            action = if (isPaused) BackupForegroundService.ACTION_RESUME else BackupForegroundService.ACTION_PAUSE
        }
        return PendingIntent.getService(
            context,
            if (isPaused) 3 else 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun stopActionPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, BackupForegroundService::class.java).apply {
            action = BackupForegroundService.ACTION_STOP
        }
        return PendingIntent.getService(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun progress(
        context: Context,
        title: String,
        summary: String,
        detail: String,
        permille: Int,
        indeterminate: Boolean,
        isPaused: Boolean = false,
    ): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n$detail"))
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppPendingIntent(context))
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(1000, permille, indeterminate)
            .addAction(
                if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (isPaused) "Resume" else "Pause",
                pauseResumePendingIntent(context, isPaused),
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                stopActionPendingIntent(context),
            )
            .build()
    }

    fun updateProgress(
        context: Context,
        title: String,
        summary: String,
        detail: String,
        permille: Int,
        indeterminate: Boolean,
        isPaused: Boolean = false,
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            progress(context, title, summary, detail, permille, indeterminate, isPaused),
        )
    }

    fun completion(
        context: Context,
        state: String,
        transferred: Int,
        skipped: Int,
        failed: Int,
    ) {
        val title = when (state) {
            "completed" -> if (failed == 0) "UBack • Backup complete" else "UBack • Completed with errors"
            "cancelled" -> "UBack • Backup stopped"
            else -> "UBack • Backup error"
        }
        val body = "Transferred: $transferred • Skipped: $skipped • Failed: $failed"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentIntent(openAppPendingIntent(context))
            .setAutoCancel(true)
            .setOngoing(false)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(COMPLETION_NOTIFICATION_ID, notification)
    }
}
