package uback.rodvieirasilva.github.io

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Shared compact timestamp (`yyyyMMdd_HHmmss`) used in generated file/folder names. */
object Timestamps {
    fun compact(epochMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(epochMs))
}
