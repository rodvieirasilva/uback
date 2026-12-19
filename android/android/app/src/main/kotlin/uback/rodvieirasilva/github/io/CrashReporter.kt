package uback.rodvieirasilva.github.io

import android.content.Context
import java.io.File
import java.time.Instant

/**
 * Last-chance crash handler: stores the stack trace locally (no telemetry) so it
 * can be inspected from Settings or `adb pull`, then lets the platform handler
 * finish the process.
 */
object CrashReporter {
    private const val CRASH_FILE = "crash/last_crash.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val file = File(appContext.cacheDir, CRASH_FILE)
                file.parentFile?.mkdirs()
                file.writeText(
                    buildString {
                        appendLine("time=${Instant.now()}")
                        appendLine("thread=${thread.name}")
                        appendLine(android.util.Log.getStackTraceString(error))
                    },
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun lastCrash(context: Context): String? = runCatching {
        File(context.cacheDir, CRASH_FILE).takeIf { it.exists() }?.readText()
    }.getOrNull()

    fun clearLastCrash(context: Context) {
        runCatching { File(context.cacheDir, CRASH_FILE).delete() }
    }
}
