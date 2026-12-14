package uback.rodvieirasilva.github.io.chat.whatsapp

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Environment
import java.io.File
import uback.rodvieirasilva.github.io.Timestamps
import uback.rodvieirasilva.github.io.UbackLog
import uback.rodvieirasilva.github.io.discovery.DiscoveredMediaItem

/**
 * Persists per-scope WhatsApp incremental delta watermarks.
 *
 * Two layers are kept:
 * - `last_row_id_<scope>`: legacy global watermark for the `message` table (kept for state.json
 *   compatibility and older archives).
 * - `table_row_id_<scope>__<table>`: one cursor per source table, so every table (including ones
 *   added by future WhatsApp versions) is backed up incrementally without duplication.
 *
 * Watermarks MUST ONLY be advanced strictly after the delta SQLite file passes
 * SMB/S3 SHA-256 read-back verification.
 */
object WhatsAppDeltaState {
    private const val TAG = "UBack"
    private const val PREFS_NAME = "uback_wa_delta_state"
    private const val LEGACY_KEY_PREFIX = "last_row_id_"
    private const val TABLE_KEY_PREFIX = "table_row_id_"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun tableKey(scope: String, table: String) = "$TABLE_KEY_PREFIX${scope}__$table"

    @Synchronized
    fun getWatermark(context: Context, scope: String): Long =
        prefs(context).getLong("$LEGACY_KEY_PREFIX$scope", 0L)

    @Synchronized
    fun commitWatermark(context: Context, scope: String, maxRowId: Long) {
        if (scope.isBlank() || maxRowId <= 0L) return
        val p = prefs(context)
        val key = "$LEGACY_KEY_PREFIX$scope"
        val current = p.getLong(key, 0L)
        if (maxRowId > current) {
            p.edit().putLong(key, maxRowId).apply()
            UbackLog.i(TAG, "Committed WhatsApp delta watermark for $scope -> _id=$maxRowId")
        }
    }

    /** Returns the stored cursor for [table], or null when the table was never exported. */
    @Synchronized
    fun getTableWatermark(context: Context, scope: String, table: String): Long? {
        val p = prefs(context)
        val key = tableKey(scope, table)
        return if (p.contains(key)) p.getLong(key, 0L) else null
    }

    @Synchronized
    fun commitTableWatermark(context: Context, scope: String, table: String, value: Long) {
        if (scope.isBlank() || table.isBlank() || value < 0L) return
        val p = prefs(context)
        val key = tableKey(scope, table)
        if (!p.contains(key)) {
            p.edit().putLong(key, value).apply()
            UbackLog.i(TAG, "Committed WhatsApp delta cursor $scope/$table -> $value")
        } else if (value > p.getLong(key, 0L)) {
            p.edit().putLong(key, value).apply()
            UbackLog.i(TAG, "Advanced WhatsApp delta cursor $scope/$table -> $value")
        }
    }

    /**
     * Commits every per-table cursor recorded inside a verified delta file, plus the legacy
     * message watermark from `delta_meta`. Called only after the upload read-back passed.
     */
    @Synchronized
    fun commitFromDeltaFile(
        context: Context,
        scope: String,
        deltaFile: File,
        fallbackMaxRowId: Long = 0L,
    ) {
        if (scope.isBlank()) return
        var legacyTo = fallbackMaxRowId
        if (deltaFile.exists() && deltaFile.length() > 0L) {
            runCatching {
                val db = SQLiteDatabase.openDatabase(
                    deltaFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY,
                )
                try {
                    if (tableExists(db, "delta_meta")) {
                        db.rawQuery("SELECT to_row_id FROM delta_meta LIMIT 1", null).use { c ->
                            if (c.moveToFirst()) legacyTo = c.getLong(0)
                        }
                    }
                    if (tableExists(db, "delta_table_meta")) {
                        db.rawQuery("SELECT table_name, to_row_id FROM delta_table_meta", null).use { c ->
                            while (c.moveToNext()) {
                                val table = c.getString(0) ?: continue
                                commitTableWatermark(context, scope, table, c.getLong(1))
                            }
                        }
                    }
                } finally {
                    db.close()
                }
            }.onFailure {
                UbackLog.w(TAG, "Could not commit WhatsApp delta cursors from ${deltaFile.name}: ${it.message}")
            }
        }
        commitWatermark(context, scope, legacyTo)
    }

    private fun tableExists(db: SQLiteDatabase, name: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(name),
        ).use { it.moveToFirst() }
}
