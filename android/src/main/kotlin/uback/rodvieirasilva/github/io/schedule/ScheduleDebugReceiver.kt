package uback.rodvieirasilva.github.io.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Debug-only hook so E2E tests can trigger scheduling deterministically (see src/debug). */
class ScheduleDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_RUN_SCHEDULE -> ScheduleWork.runNow(context.applicationContext)
            ACTION_CANCEL_SCHEDULE -> ScheduleWork.cancel(context.applicationContext)
        }
    }

    companion object {
        const val ACTION_RUN_SCHEDULE = "uback.rodvieirasilva.github.io.RUN_SCHEDULE"
        const val ACTION_CANCEL_SCHEDULE = "uback.rodvieirasilva.github.io.CANCEL_SCHEDULE"
    }
}
