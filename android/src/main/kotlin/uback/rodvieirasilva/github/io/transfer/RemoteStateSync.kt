package uback.rodvieirasilva.github.io.transfer

import android.content.Context
import android.os.Build
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.UbackLog

/**
 * Syncs UBack's persistent backup state (incremental WhatsApp & Telegram watermarks,
 * cumulative totals, device info, and recent execution summaries) between local
 * `SharedPreferences` and `{basePath}/{device}/.uback/state.json` on SMB or S3.
 *
 * Ensures reinstalling UBack, switching keystores, or moving to a new phone never restarts
 * Telegram or WhatsApp delta backfill from scratch, while giving the user a clean,
 * inspectable JSON audit log of backup runs right inside their backup folder.
 */
object RemoteStateSync {
    private const val TAG = "UBack"
    private const val STATE_SCHEMA_VERSION = 2
    private const val MAX_RECENT_EXECUTIONS = 25

    private const val WA_PREFS = "uback_wa_delta_state"
    private const val TG_PREFS = "uback_telegram_delta_state"
    private const val EXEC_PREFS = "uback_execution_state"
    private const val TG_SCHEMA_KEY = "schema_version"
    private const val TG_WM_PREFIX = "chat_wm_"
    private const val TG_BF_PREFIX = "chat_bf_"
    private const val EXEC_HISTORY_KEY = "recent_executions_json"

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

    /** Reads the local execution history (synced with every destination). */
    fun history(context: Context, limit: Int = 5): History {
        val prefs = context.getSharedPreferences(EXEC_PREFS, Context.MODE_PRIVATE)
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
        val prefs = context.getSharedPreferences(EXEC_PREFS, Context.MODE_PRIVATE)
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
            .putString(EXEC_HISTORY_KEY, JSONArray(merged).toString())
            .apply()
    }

    fun exportStateJson(context: Context, deviceFolder: String = ""): String {
        val nowMs = System.currentTimeMillis()
        val root = JSONObject()
        root.put("schemaVersion", STATE_SCHEMA_VERSION)
        root.put("updatedAtMs", nowMs)
        root.put("updatedAtIso", formatIso(nowMs))

        val appVersion = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            (info.versionName ?: "1.0.0").substringBefore('+')
        }.getOrDefault("unknown")

        root.put(
            "device",
            JSONObject()
                .put("deviceFolder", deviceFolder)
                .put("model", Build.MODEL ?: "")
                .put("manufacturer", Build.MANUFACTURER ?: "")
                .put("androidSdk", Build.VERSION.SDK_INT)
                .put("appVersion", appVersion),
        )

        val execPrefs = context.getSharedPreferences(EXEC_PREFS, Context.MODE_PRIVATE)
        val lastRunAtMs = execPrefs.getLong("lastRunAtMs", 0L)
        val lastSuccessAtMs = execPrefs.getLong("lastSuccessfulRunAtMs", 0L)
        root.put(
            "totals",
            JSONObject()
                .put("totalRuns", execPrefs.getLong("totalRuns", 0L))
                .put("successfulRuns", execPrefs.getLong("successfulRuns", 0L))
                .put("totalFilesTransferred", execPrefs.getLong("totalFilesTransferred", 0L))
                .put("totalFilesSkipped", execPrefs.getLong("totalFilesSkipped", 0L))
                .put("totalFilesFailed", execPrefs.getLong("totalFilesFailed", 0L))
                .put("totalBytesTransferred", execPrefs.getLong("totalBytesTransferred", 0L))
                .put("lastRunAtMs", lastRunAtMs)
                .put("lastRunAtIso", if (lastRunAtMs > 0L) formatIso(lastRunAtMs) else "")
                .put("lastSuccessfulRunAtMs", lastSuccessAtMs)
                .put(
                    "lastSuccessfulRunAtIso",
                    if (lastSuccessAtMs > 0L) formatIso(lastSuccessAtMs) else "",
                ),
        )

        val recent = loadRecentExecutions(execPrefs)
        if (recent.isNotEmpty()) {
            root.put("lastExecution", recent.first())
        }
        root.put("recentExecutions", JSONArray(recent))

        val waObj = JSONObject()
        val waPrefs = context.getSharedPreferences(WA_PREFS, Context.MODE_PRIVATE)
        for ((k, v) in waPrefs.all) {
            if (v is Number) waObj.put(k, v.toLong())
        }
        root.put("whatsapp", waObj)

        val tgPrefs = context.getSharedPreferences(TG_PREFS, Context.MODE_PRIVATE)
        val tgChats = JSONObject()
        val chatIds = LinkedHashSet<String>()
        for (k in tgPrefs.all.keys) {
            when {
                k.startsWith(TG_WM_PREFIX) -> chatIds.add(k.removePrefix(TG_WM_PREFIX))
                k.startsWith(TG_BF_PREFIX) -> chatIds.add(k.removePrefix(TG_BF_PREFIX))
            }
        }
        for (cid in chatIds) {
            val wm = tgPrefs.getLong("$TG_WM_PREFIX$cid", 0L)
            val bf = tgPrefs.getLong("$TG_BF_PREFIX$cid", 0L)
            tgChats.put(cid, JSONObject().put("wm", wm).put("bf", bf))
        }
        val tgObj = JSONObject()
            .put("schemaVersion", tgPrefs.getInt(TG_SCHEMA_KEY, 3))
            .put("chats", tgChats)
        root.put("telegram", tgObj)
        return root.toString(2)
    }

    @Synchronized
    fun mergeRemoteStateJson(context: Context, jsonStr: String): Int {
        var mergedCount = 0
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return 0

        // 1. Merge WhatsApp watermarks & per-table cursors (monotonically increasing).
        // Per-table cursors may legitimately be 0 (full import), so a remote value wins when it is
        // greater OR when the key is absent locally.
        val waObj = root.optJSONObject("whatsapp")
        if (waObj != null) {
            val waPrefs = context.getSharedPreferences(WA_PREFS, Context.MODE_PRIVATE)
            val editor = waPrefs.edit()
            val keys = waObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val remoteVal = waObj.optLong(k, 0L)
                val hasLocal = waPrefs.contains(k)
                val localVal = waPrefs.getLong(k, 0L)
                if (!hasLocal || remoteVal > localVal) {
                    editor.putLong(k, remoteVal)
                    mergedCount++
                }
            }
            editor.apply()
        }

        // 2. Merge Telegram dual-cursor watermarks
        val tgObj = root.optJSONObject("telegram")
        val tgChats = tgObj?.optJSONObject("chats")
        if (tgChats != null) {
            val tgPrefs = context.getSharedPreferences(TG_PREFS, Context.MODE_PRIVATE)
            val editor = tgPrefs.edit()
            val remoteSchema = tgObj.optInt("schemaVersion", 3)
            if (remoteSchema > tgPrefs.getInt(TG_SCHEMA_KEY, 0)) {
                editor.putInt(TG_SCHEMA_KEY, remoteSchema)
            }
            val keys = tgChats.keys()
            while (keys.hasNext()) {
                val cid = keys.next()
                val entry = tgChats.optJSONObject(cid) ?: continue
                val remoteWm = entry.optLong("wm", 0L)
                val remoteBf = entry.optLong("bf", 0L)
                val localWm = tgPrefs.getLong("$TG_WM_PREFIX$cid", 0L)
                val localBf = tgPrefs.getLong("$TG_BF_PREFIX$cid", 0L)

                val bestWm = maxOf(localWm, remoteWm)
                val bestBf = when {
                    (localWm > 0L && localBf == 0L) || (remoteWm > 0L && remoteBf == 0L) -> 0L
                    localBf > 0L && remoteBf > 0L -> minOf(localBf, remoteBf)
                    localBf > 0L -> localBf
                    else -> remoteBf
                }
                if (bestWm != localWm || bestBf != localBf) {
                    editor.putLong("$TG_WM_PREFIX$cid", bestWm)
                    editor.putLong("$TG_BF_PREFIX$cid", bestBf)
                    mergedCount++
                }
            }
            editor.apply()
        }

        // 3. Merge cumulative totals and recent execution history
        val execPrefs = context.getSharedPreferences(EXEC_PREFS, Context.MODE_PRIVATE)
        val execEditor = execPrefs.edit()
        var execChanged = false
        val remoteTotals = root.optJSONObject("totals")
        if (remoteTotals != null) {
            val totalKeys = listOf(
                "totalRuns",
                "successfulRuns",
                "totalFilesTransferred",
                "totalFilesSkipped",
                "totalFilesFailed",
                "totalBytesTransferred",
                "lastRunAtMs",
                "lastSuccessfulRunAtMs",
            )
            for (k in totalKeys) {
                val remoteVal = remoteTotals.optLong(k, 0L)
                val localVal = execPrefs.getLong(k, 0L)
                if (remoteVal > localVal) {
                    execEditor.putLong(k, remoteVal)
                    execChanged = true
                }
            }
        }
        val remoteHistoryArr = root.optJSONArray("recentExecutions")
        if (remoteHistoryArr != null && remoteHistoryArr.length() > 0) {
            val remoteList = mutableListOf<JSONObject>()
            for (i in 0 until remoteHistoryArr.length()) {
                remoteHistoryArr.optJSONObject(i)?.let { remoteList.add(it) }
            }
            val localList = loadRecentExecutions(execPrefs)
            val merged = mergeExecutionLists(localList, remoteList)
            if (merged.size > localList.size || (localList.isEmpty() && merged.isNotEmpty())) {
                execEditor.putString(EXEC_HISTORY_KEY, JSONArray(merged).toString())
                execChanged = true
            }
        }
        if (execChanged) {
            execEditor.apply()
            mergedCount++
        }

        return mergedCount
    }

    fun pullAndMergeFromSmb(
        context: Context,
        smbClient: SmbTransferClient,
        basePath: String,
        deviceFolder: String,
    ) {
        val stateRel = listOf(basePath, deviceFolder, ".uback", "state.json")
            .filter { it.isNotBlank() }
            .joinToString("/")
        runCatching {
            val bytes = smbClient.readSmallFileBytes(stateRel) ?: return
            val merged = mergeRemoteStateJson(context, bytes.toString(Charsets.UTF_8))
            UbackLog.i(TAG, "RemoteStateSync: merged $merged update(s) from SMB $stateRel")
        }.onFailure { e ->
            UbackLog.w(TAG, "RemoteStateSync: SMB pull skipped ($stateRel): ${e.message}")
        }
    }

    fun pushStateToSmb(
        context: Context,
        smbClient: SmbTransferClient,
        basePath: String,
        deviceFolder: String,
    ) {
        val remoteDirRel = listOf(basePath, deviceFolder, ".uback")
            .filter { it.isNotBlank() }
            .joinToString("/")
        try {
            val bytes = exportStateJson(context, deviceFolder).toByteArray(Charsets.UTF_8)
            smbClient.writeSmallFileVerified(
                remoteDirRel = remoteDirRel,
                fileName = "state.json",
                bytes = bytes,
            )
            UbackLog.i(TAG, "RemoteStateSync: saved verified SMB $remoteDirRel/state.json (${bytes.size} bytes)")
        } catch (e: Throwable) {
            UbackLog.w(TAG, "RemoteStateSync: SMB push skipped: ${e.message}")
        }
    }

    fun pullAndMergeFromS3(
        context: Context,
        s3Cfg: S3BackupClient.S3Config,
        deviceFolder: String,
    ) {
        val relPath = listOf(deviceFolder, ".uback", "state.json")
            .filter { it.isNotBlank() }
            .joinToString("/")
        runCatching {
            val bytes = S3BackupClient.readSmallObjectBytes(s3Cfg, relPath) ?: return
            val merged = mergeRemoteStateJson(context, bytes.toString(Charsets.UTF_8))
            UbackLog.i(TAG, "RemoteStateSync: merged $merged update(s) from S3 $relPath")
        }.onFailure { e ->
            UbackLog.w(TAG, "RemoteStateSync: S3 pull skipped ($relPath): ${e.message}")
        }
    }

    fun pushStateToS3(
        context: Context,
        s3Cfg: S3BackupClient.S3Config,
        deviceFolder: String,
    ) {
        val relPath = listOf(deviceFolder, ".uback", "state.json")
            .filter { it.isNotBlank() }
            .joinToString("/")
        val tmpFile = File(context.cacheDir, "uback_state_sync_s3.json")
        try {
            tmpFile.writeText(exportStateJson(context, deviceFolder), Charsets.UTF_8)
            S3BackupClient.uploadAndVerify(
                cfg = s3Cfg,
                localFile = tmpFile,
                relativePath = relPath,
            )
            UbackLog.i(TAG, "RemoteStateSync: saved verified S3 $relPath")
        } catch (e: Throwable) {
            UbackLog.w(TAG, "RemoteStateSync: S3 push skipped: ${e.message}")
        } finally {
            runCatching { tmpFile.delete() }
        }
    }

    private fun loadRecentExecutions(prefs: android.content.SharedPreferences): List<JSONObject> {
        val raw = prefs.getString(EXEC_HISTORY_KEY, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out.add(it) }
        }
        return out
    }

    private fun mergeExecutionLists(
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

    private fun formatIso(epochMs: Long): String =
        runCatching { DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMs)) }
            .getOrDefault("")
}
