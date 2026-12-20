package uback.rodvieirasilva.github.io

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import uback.rodvieirasilva.github.io.settings.SelfExports
import uback.rodvieirasilva.github.io.root.RootStaging

/**
 * Process-wide setup that must also run for background workers (no Activity):
 * log level, StrictMode on debug builds and the local crash handler.
 */
class UbackApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        UbackLog.verbose = debuggable
        if (debuggable) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build(),
            )
        }
        CrashReporter.install(this)
        // Persisted run logs (redacted) feed the `uback.logs` backup source.
        runCatching { UbackLog.attachFileSink(SelfExports.logDir(this)) }
        // A killed run leaves its staged root copies behind: sweep them at start.
        // No run can be active before onCreate, so this never deletes live data.
        runCatching { RootStaging.clear(this) }
    }
}
