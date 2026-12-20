package uback.rodvieirasilva.github.io

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single log entry point for the app.
 *
 * `verbose` is enabled only on debuggable builds, so `d`/`i` calls become no-ops
 * in release while warnings and errors are always kept.
 *
 * An optional file sink writes redacted lines to one file per day, keeping the
 * last [KEEP_DAYS] files; it is what the `uback.logs` source backs up.
 */
object UbackLog {
    @Volatile
    var verbose: Boolean = false

    private const val KEEP_DAYS = 7
    private val lock = Any()
    private var sink: File? = null
    private val dayFormat = SimpleDateFormat("yyyyMMdd", Locale.US)
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    fun d(tag: String, message: String) {
        if (verbose) {
            android.util.Log.d(tag, message)
            write("D", tag, message)
        }
    }

    fun i(tag: String, message: String) {
        if (verbose) {
            android.util.Log.i(tag, message)
            write("I", tag, message)
        }
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        android.util.Log.w(tag, message, error)
        write("W", tag, message + (error?.let { " (${it.message})" } ?: ""))
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        android.util.Log.e(tag, message, error)
        write("E", tag, message + (error?.let { " (${it.message})" } ?: ""))
    }

    /** Starts writing to `dir/uback-YYYYMMDD.log`, pruning older files. */
    fun attachFileSink(dir: File) {
        runCatching {
            dir.mkdirs()
            dir.listFiles()
                ?.filter { it.name.matches(Regex("uback-\\d{8}\\.log")) }
                ?.sortedBy { it.name }
                ?.dropLast(KEEP_DAYS - 1)
                ?.forEach { it.delete() }
            synchronized(lock) {
                sink = File(dir, "uback-${dayFormat.format(Date())}.log")
            }
        }
    }

    /** Visible for tests: the current sink file (null when unattached). */
    fun sinkFile(): File? = synchronized(lock) { sink }

    private fun write(level: String, tag: String, message: String) {
        val file = synchronized(lock) { sink } ?: return
        val line = "${timeFormat.format(Date())} $level/$tag: ${LogRedactor.redact(message)}\n"
        synchronized(lock) {
            runCatching { file.appendText(line) }
        }
    }
}
