package uback.rodvieirasilva.github.io

/**
 * Single log entry point for the app.
 *
 * [verbose] is enabled only on debuggable builds, so `d`/`i` calls become no-ops
 * in release while warnings and errors are always kept.
 */
object UbackLog {
    @Volatile
    var verbose: Boolean = false

    fun d(tag: String, message: String) {
        if (verbose) UbackLog.d(tag, message)
    }

    fun i(tag: String, message: String) {
        if (verbose) UbackLog.i(tag, message)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        UbackLog.w(tag, message, error)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        UbackLog.e(tag, message, error)
    }
}
