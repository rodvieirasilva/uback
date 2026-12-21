package uback.rodvieirasilva.github.io.transfer.state

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local execution log (cumulative counters + the most recent runs), mirrored to
 * `{basePath}/{device}/.uback/state.json` by [RemoteStateSync].
 */
object ExecutionHistory {
    internal const val PREFS_NAME = "uback_execution_state"
    internal const val HISTORY_KEY = "recent_executions_json"
    private const val MAX_RECENT_EXECUTIONS = 25

    data class ExecutionSummary(
        val startedAtMs: Long,
        val finishedAtMs: Long,
        val durationMs: Long,
        val mode: String,
        val destinationType: String,
        val status: String,
        val totalItems: Int,
        val transferred: Int,
        val skipped: Int,
        val failed: Int,
        val bytesTransferred: Long,
        val errorCount: Int,
        val sources: List<String>,
        val trigger: String = "manual",
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("startedAtMs", startedAtMs)
            .put("startedAtIso", formatIso(startedAtMs))
            .put("finishedAtMs", finishedAtMs)
            .put("finishedAtIso", formatIso(finishedAtMs))
            .put("durationMs", durationMs)
            .put("mode", mode)
            .put("destinationType", destinationType)
            .put("status", status)
            .put("totalItems", totalItems)
            .put("transferred", transferred)
            .put("skipped", skipped)
            .put("failed", failed)
            .put("bytesTransferred", bytesTransferred)
            .put("errorCount", errorCount)
            .put("sources", JSONArray(sources))
            .put("trigger", trigger)
    }

    /** One finished run, as shown in the history card. */
    data class ExecutionRecord(
        val startedAtMs: Long,
        val status: String,
        val mode: String,
        val transferred: Int,
        val skipped: Int,
        val failed: Int,
        val bytesTransferred: Long,
        val sources: List<String>,
        val trigger: String,
    )

    /** Cumulative counters plus the most recent runs. */
    data class History(
        val totalRuns: Long,
        val successfulRuns: Long,
        val filesTransferred: Long,
        val filesFailed: Long,
        val bytesTransferred: Long,
        val lastRunAtMs: Long,
        val lastSuccessfulAtMs: Long,
        val executions: List<ExecutionRecord>,
    )

    internal fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Reads the local execution history (synced with every destination). */
    fun history(context: Context, limit: Int = 5): History {
        val prefs = prefs(context)
        return History(
            totalRuns = prefs.getLong("totalRuns", 0L),
            successfulRuns = prefs.getLong("successfulRuns", 0L),
            filesTransferred = prefs.getLong("totalFilesTransferred", 0L),
            filesFailed = prefs.getLong("totalFilesFailed", 0L),
            bytesTransferred = prefs.getLong("totalBytesTransferred", 0L),
            lastRunAtMs = prefs.getLong("lastRunAtMs", 0L),
            lastSuccessfulAtMs = prefs.getLong("lastSuccessfulRunAtMs", 0L),
            executions = loadRecentExecutions(prefs).take(limit).map { obj ->
                ExecutionRecord(
                    startedAtMs = obj.optLong("startedAtMs"),
                    status = obj.optString("status"),
                    mode = obj.optString("mode"),
                    transferred = obj.optInt("transferred"),
                    skipped = obj.optInt("skipped"),
                    failed = obj.optInt("failed"),
                    bytesTransferred = obj.optLong("bytesTransferred"),
                    sources = obj.optJSONArray("sources")?.let { array ->
                        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                    } ?: emptyList(),
                    trigger = obj.optString("trigger", "manual"),
                )
            },
        )
    }

    @Synchronized
    fun recordExecution(context: Context, summary: ExecutionSummary) {
        val prefs = prefs(context)
        val totalRuns = prefs.getLong("totalRuns", 0L) + 1L
        val successfulRuns = prefs.getLong("successfulRuns", 0L) +
            if (summary.status == "completed") 1L else 0L
        val totalTransferred = prefs.getLong("totalFilesTransferred", 0L) + summary.transferred
        val totalSkipped = prefs.getLong("totalFilesSkipped", 0L) + summary.skipped
        val totalFailed = prefs.getLong("totalFilesFailed", 0L) + summary.failed
        val totalBytes = prefs.getLong("totalBytesTransferred", 0L) + summary.bytesTransferred
        val lastSuccess = if (summary.status == "completed") {
            summary.finishedAtMs
        } else {
            prefs.getLong("lastSuccessfulRunAtMs", 0L)
        }

        val existing = loadRecentExecutions(prefs)
        val merged = mergeExecutionLists(listOf(summary.toJson()), existing)

        prefs.edit()
            .putLong("totalRuns", totalRuns)
            .putLong("successfulRuns", successfulRuns)
            .putLong("totalFilesTransferred", totalTransferred)
            .putLong("totalFilesSkipped", totalSkipped)
            .putLong("totalFilesFailed", totalFailed)
            .putLong("totalBytesTransferred", totalBytes)
            .putLong("lastRunAtMs", summary.finishedAtMs)
            .putLong("lastSuccessfulRunAtMs", lastSuccess)
            .putString(HISTORY_KEY, JSONArray(merged).toString())
            .apply()
    }

    internal fun loadRecentExecutions(prefs: SharedPreferences): List<JSONObject> {
        val raw = prefs.getString(HISTORY_KEY, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out.add(it) }
        }
        return out
    }

    internal fun mergeExecutionLists(
        primary: List<JSONObject>,
        secondary: List<JSONObject>,
    ): List<JSONObject> {
        val byStart = LinkedHashMap<Long, JSONObject>()
        for (item in primary + secondary) {
            val key = item.optLong("startedAtMs", 0L)
            if (key <= 0L) continue
            val existing = byStart[key]
            if (existing == null || item.optLong("finishedAtMs", 0L) > existing.optLong("finishedAtMs", 0L)) {
                byStart[key] = item
            }
        }
        return byStart.values
            .sortedByDescending { it.optLong("startedAtMs", 0L) }
            .take(MAX_RECENT_EXECUTIONS)
    }

    internal fun formatIso(epochMs: Long): String =
        runCatching { DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMs)) }
            .getOrDefault("")
}
