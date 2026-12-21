package uback.rodvieirasilva.github.io.transfer.state

import android.content.Context
import android.os.Build
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import uback.rodvieirasilva.github.io.UbackLog
import uback.rodvieirasilva.github.io.transfer.S3BackupClient
import uback.rodvieirasilva.github.io.transfer.SmbTransferClient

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

    private const val WA_PREFS = "uback_wa_delta_state"
    private const val TG_PREFS = "uback_telegram_delta_state"
    private const val TG_SCHEMA_KEY = "schema_version"
    private const val TG_WM_PREFIX = "chat_wm_"
    private const val TG_BF_PREFIX = "chat_bf_"

    fun exportStateJson(context: Context, deviceFolder: String = ""): String {
        val nowMs = System.currentTimeMillis()
        val root = JSONObject()
        root.put("schemaVersion", STATE_SCHEMA_VERSION)
        root.put("updatedAtMs", nowMs)
        root.put("updatedAtIso", ExecutionHistory.formatIso(nowMs))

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

        val execPrefs = ExecutionHistory.prefs(context)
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
                .put("lastRunAtIso", if (lastRunAtMs > 0L) ExecutionHistory.formatIso(lastRunAtMs) else "")
                .put("lastSuccessfulRunAtMs", lastSuccessAtMs)
                .put(
                    "lastSuccessfulRunAtIso",
                    if (lastSuccessAtMs > 0L) ExecutionHistory.formatIso(lastSuccessAtMs) else "",
                ),
        )

        val recent = ExecutionHistory.loadRecentExecutions(execPrefs)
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
        val execPrefs = ExecutionHistory.prefs(context)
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
            val localList = ExecutionHistory.loadRecentExecutions(execPrefs)
            val merged = ExecutionHistory.mergeExecutionLists(localList, remoteList)
            if (merged.size > localList.size || (localList.isEmpty() && merged.isNotEmpty())) {
                execEditor.putString(ExecutionHistory.HISTORY_KEY, JSONArray(merged).toString())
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
}
