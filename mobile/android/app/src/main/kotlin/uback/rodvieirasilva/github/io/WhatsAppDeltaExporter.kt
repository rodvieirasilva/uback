package uback.rodvieirasilva.github.io

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Environment
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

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

/**
 * Decrypts local WhatsApp `.crypt15` databases on-device (using the user's 64-digit key) and
 * exports an incremental self-contained SQLite delta file (`msgstore_delta_*.db`) covering
 * EVERY table in the msgstore database.
 *
 * Per table:
 * - Known table: only rows after the stored cursor (`_id`, integer primary key, or `rowid`).
 * - New table (never exported, e.g. added by a WhatsApp update): ALL rows are imported.
 * - Table without any usable cursor: imported in full when its row count changed.
 *
 * Guarantees:
 * - Zero duplication of previously backed-up rows.
 * - Deleted messages stay safely preserved in earlier delta `.db` files on the NAS.
 * - Full decrypted DB is always wiped from app cache immediately after delta extraction.
 */
object WhatsAppDeltaExporter {

    private const val TAG = "UBack"
    private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HHmmss")

    private data class ScopeSpec(
        val scope: String,
        val sourceId: String,
        val remoteSubpath: String,
        val candidateDirs: List<String>,
    )

    private val SCOPES = listOf(
        ScopeSpec(
            scope = "whatsapp",
            sourceId = "whatsapp.deltas",
            remoteSubpath = "whatsapp/deltas",
            candidateDirs = listOf(
                "Android/media/com.whatsapp/WhatsApp/Databases",
                "WhatsApp/Databases",
            ),
        ),
        ScopeSpec(
            scope = "whatsapp_business",
            sourceId = "whatsapp_business.deltas",
            remoteSubpath = "whatsapp-business/deltas",
            candidateDirs = listOf(
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Databases",
            ),
        ),
    )

    private data class TablePlan(
        val tableName: String,
        val cursorColumn: String?,
        val minValue: Long,
        val fromValue: Long,
        val toValue: Long,
        val rowCount: Long,
        val fullCopy: Boolean,
    )

    private data class CursorStats(val min: Long, val max: Long, val count: Long)

    private data class ColumnInfo(val name: String, val type: String, val pk: Int)

    fun estimateStats(
        context: Context,
        whatsappKey: String?,
    ): Map<String, Map<String, Any>> {
        val validKey = WhatsAppCrypt15Decryptor.normalizeHexKey(whatsappKey) != null
        val out = mutableMapOf<String, Map<String, Any>>()
        for (spec in SCOPES) {
            val latest = findLatestCrypt15(spec)
            out[spec.sourceId] = when {
                latest == null -> mapOf("count" to 0, "totalBytes" to 0L)
                !validKey -> mapOf(
                    "count" to 0,
                    "totalBytes" to 0L,
                    "statusNote" to "Set 64-digit key in Settings",
                )
                else -> {
                    val estBytes = maxOf(4096L, latest.length() / 10L)
                    mapOf("count" to 1, "totalBytes" to estBytes)
                }
            }
        }
        return out
    }

    fun exportEnabledDeltas(
        context: Context,
        enabledSources: Set<String>,
        whatsappKey: String?,
    ): List<DiscoveredMediaItem> {
        val normKey = WhatsAppCrypt15Decryptor.normalizeHexKey(whatsappKey) ?: return emptyList()
        val out = mutableListOf<DiscoveredMediaItem>()
        for (spec in SCOPES) {
            if (spec.sourceId !in enabledSources) continue
            runCatching { exportScopeDelta(context, spec, normKey) }
                .onFailure { UbackLog.w(TAG, "WhatsApp delta export failed for ${spec.scope}: ${it.message}") }
                .getOrNull()?.let { out.add(it) }
        }
        return out
    }

    private fun findLatestCrypt15(spec: ScopeSpec): File? {
        val root = Environment.getExternalStorageDirectory()
        val candidates = mutableListOf<File>()
        for (rel in spec.candidateDirs) {
            val dir = File(root, rel)
            if (!dir.exists() || !dir.isDirectory) continue
            val files = dir.listFiles { f ->
                f.isFile && f.length() > 48L && f.name.endsWith(".crypt15", ignoreCase = true) &&
                    f.name.startsWith("msgstore", ignoreCase = true) &&
                    !f.name.startsWith("msgstore-increment", ignoreCase = true)
            } ?: continue
            candidates.addAll(files)
        }
        if (candidates.isEmpty()) return null
        // Always pick the newest full msgstore .crypt15 backup (canonical or dated).
        return candidates.maxByOrNull { it.lastModified() }
    }

    private fun exportScopeDelta(
        context: Context,
        spec: ScopeSpec,
        normKey64: String,
    ): DiscoveredMediaItem? {
        val cryptFile = findLatestCrypt15(spec) ?: return null
        val cacheDir = File(context.cacheDir, "uback_wa_delta").apply { mkdirs() }
        val decryptedFile = File(cacheDir, "${spec.scope}_decrypted_${System.currentTimeMillis()}.db")

        try {
            WhatsAppCrypt15Decryptor.decryptToSqliteFile(cryptFile, normKey64, decryptedFile)
            return buildDeltaDatabase(context, spec, cryptFile, decryptedFile, cacheDir)
        } finally {
            // Always remove full decrypted DB immediately after extracting the delta!
            runCatching { decryptedFile.delete() }
            runCatching { File("${decryptedFile.absolutePath}-wal").delete() }
            runCatching { File("${decryptedFile.absolutePath}-shm").delete() }
        }
    }

    private fun buildDeltaDatabase(
        context: Context,
        spec: ScopeSpec,
        cryptFile: File,
        decryptedFile: File,
        cacheDir: File,
    ): DiscoveredMediaItem? {
        val srcDb = SQLiteDatabase.openDatabase(
            decryptedFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        try {
            val tables = listUserTables(srcDb)
            if (tables.isEmpty()) {
                UbackLog.w(TAG, "No tables found in ${cryptFile.name}")
                return null
            }

            val plans = tables.mapNotNull { planTable(context, spec, srcDb, it) }
            if (plans.isEmpty()) {
                UbackLog.i(TAG, "WhatsApp delta (${spec.scope}): no new rows in any table (skipped)")
                return null
            }

            val msgTable = when {
                "message" in tables -> "message"
                "messages" in tables -> "messages"
                else -> "none"
            }
            val msgPlan = plans.firstOrNull { it.tableName == msgTable }
            val minRowId = msgPlan?.minValue ?: 0L
            val maxRowId = msgPlan?.toValue ?: 0L
            val newCount = msgPlan?.rowCount ?: 0L

            val stamp = LocalDate.now().format(dateFmt)
            val clock = LocalTime.now().format(timeFmt)
            val deltaFile = File(cacheDir, "msgstore_delta_${stamp}_${clock}_${minRowId}_${maxRowId}.db")
            runCatching { deltaFile.delete() }

            val dstDb = SQLiteDatabase.openOrCreateDatabase(deltaFile, null)
            try {
                dstDb.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
                dstDb.execSQL("PRAGMA foreign_keys=OFF")
                dstDb.beginTransaction()
                try {
                    dstDb.execSQL(
                        """
                        CREATE TABLE delta_meta (
                            scope TEXT NOT NULL,
                            source_file TEXT NOT NULL,
                            exported_at_ms INTEGER NOT NULL,
                            from_row_id INTEGER NOT NULL,
                            to_row_id INTEGER NOT NULL,
                            message_count INTEGER NOT NULL,
                            message_table TEXT NOT NULL
                        )
                        """.trimIndent(),
                    )
                    dstDb.execSQL(
                        "INSERT INTO delta_meta VALUES (?, ?, ?, ?, ?, ?, ?)",
                        arrayOf<Any>(spec.scope, cryptFile.name, System.currentTimeMillis(), minRowId, maxRowId, newCount, msgTable),
                    )
                    dstDb.execSQL(
                        """
                        CREATE TABLE delta_table_meta (
                            table_name TEXT NOT NULL,
                            cursor_column TEXT,
                            from_row_id INTEGER NOT NULL,
                            to_row_id INTEGER NOT NULL,
                            row_count INTEGER NOT NULL,
                            full_copy INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )

                    for (plan in plans) {
                        val cursor = plan.cursorColumn
                        if (cursor == null || plan.fullCopy) {
                            // New table (or no usable cursor): import every row.
                            copyTableSubset(
                                srcDb = srcDb,
                                dstDb = dstDb,
                                tableName = plan.tableName,
                                whereClause = "1 = 1",
                                whereArgs = emptyArray(),
                            )
                        } else {
                            copyTableSubset(
                                srcDb = srcDb,
                                dstDb = dstDb,
                                tableName = plan.tableName,
                                whereClause = "${quoteCursor(cursor)} > ?",
                                whereArgs = arrayOf(plan.fromValue.toString()),
                            )
                        }
                        dstDb.execSQL(
                            "INSERT INTO delta_table_meta VALUES (?, ?, ?, ?, ?, ?)",
                            arrayOf<Any?>(
                                plan.tableName,
                                cursor,
                                plan.fromValue,
                                plan.toValue,
                                plan.rowCount,
                                if (plan.fullCopy) 1 else 0,
                            ),
                        )
                    }

                    dstDb.setTransactionSuccessful()
                } finally {
                    dstDb.endTransaction()
                }
            } finally {
                dstDb.close()
                runCatching { File("${deltaFile.absolutePath}-journal").delete() }
            }

            if (!deltaFile.exists() || deltaFile.length() <= 0L) return null
            UbackLog.i(
                TAG,
                "Exported WhatsApp SQLite delta (${spec.scope}): ${deltaFile.name} " +
                    "(${plans.size} tables, $newCount new messages, _id $minRowId..$maxRowId, ${deltaFile.length()} bytes)",
            )
            return DiscoveredMediaItem(
                id = "wa_delta_${spec.scope}_${stamp}_${clock}_${minRowId}_${maxRowId}",
                contentUri = null,
                fileName = deltaFile.name,
                localPath = deltaFile.absolutePath,
                sourceId = spec.sourceId,
                sourceFolder = spec.remoteSubpath,
                sizeBytes = deltaFile.length(),
                createdAtMs = System.currentTimeMillis(),
                mimeType = "application/vnd.sqlite3",
                isSnapshot = true,
                isReadOnly = true,
                deltaScope = spec.scope,
                deltaMaxRowId = maxRowId,
            )
        } finally {
            srcDb.close()
        }
    }

    private fun planTable(
        context: Context,
        spec: ScopeSpec,
        db: SQLiteDatabase,
        table: String,
    ): TablePlan? {
        val stored = WhatsAppDeltaState.getTableWatermark(context, spec.scope, table)
        val cursor = resolveCursorColumn(db, table)

        if (cursor == null) {
            // WITHOUT ROWID table with no integer key: import fully when new or when its size changed.
            val count = countRows(db, table)
            if (stored != null && stored == count) return null
            return TablePlan(
                tableName = table,
                cursorColumn = null,
                minValue = 0L,
                fromValue = 0L,
                toValue = count,
                rowCount = count,
                fullCopy = true,
            )
        }

        // Upgrade path: seed the message cursor from the legacy global watermark.
        val legacy = if (stored == null && (table == "message" || table == "messages")) {
            WhatsAppDeltaState.getWatermark(context, spec.scope)
        } else {
            0L
        }
        val from = stored ?: legacy
        val stats = cursorStats(db, table, cursor, from)
        if (stats.count <= 0L) return null
        return TablePlan(
            tableName = table,
            cursorColumn = cursor,
            minValue = stats.min,
            fromValue = from,
            toValue = stats.max,
            rowCount = stats.count,
            fullCopy = from <= 0L,
        )
    }

    private fun cursorStats(
        db: SQLiteDatabase,
        table: String,
        cursor: String,
        from: Long,
    ): CursorStats {
        val c = quoteCursor(cursor)
        db.rawQuery(
            "SELECT MIN($c), MAX($c), COUNT(*) FROM ${quoteId(table)} WHERE $c > ?",
            arrayOf(from.toString()),
        ).use { cur ->
            if (!cur.moveToFirst()) return CursorStats(0L, 0L, 0L)
            return CursorStats(
                min = if (cur.isNull(0)) 0L else cur.getLong(0),
                max = if (cur.isNull(1)) 0L else cur.getLong(1),
                count = cur.getLong(2),
            )
        }
    }

    private fun countRows(db: SQLiteDatabase, table: String): Long =
        db.rawQuery("SELECT COUNT(*) FROM ${quoteId(table)}", null).use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        }

    private fun resolveCursorColumn(db: SQLiteDatabase, table: String): String? {
        val cols = columnInfos(db, table)
        val id = cols.firstOrNull { it.name == "_id" && hasIntegerAffinity(it.type) }
        if (id != null) return "_id"
        val pkCols = cols.filter { it.pk > 0 }
        if (pkCols.size == 1 && hasIntegerAffinity(pkCols[0].type)) return pkCols[0].name
        return if (isRowidTable(db, table)) "rowid" else null
    }

    private fun hasIntegerAffinity(type: String): Boolean =
        type.isBlank() || type.contains("INT", ignoreCase = true)

    private fun isRowidTable(db: SQLiteDatabase, table: String): Boolean {
        val sql = getCreateTableSql(db, table) ?: return false
        return !sql.contains("WITHOUT ROWID", ignoreCase = true)
    }

    private fun listUserTables(db: SQLiteDatabase): List<String> {
        val all = mutableListOf<Pair<String, String?>>()
        db.rawQuery("SELECT name, sql FROM sqlite_master WHERE type='table'", null).use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                all.add(name to if (c.isNull(1)) null else c.getString(1))
            }
        }
        val virtualBases = all.filter {
            it.second?.trimStart()?.startsWith("CREATE VIRTUAL TABLE", ignoreCase = true) == true
        }.map { it.first }
        return all.asSequence()
            .map { it.first }
            .filter { name ->
                !name.startsWith("sqlite_") &&
                    name !in virtualBases &&
                    virtualBases.none { name.startsWith("${it}_") }
            }
            .sorted()
            .toList()
    }

    private fun copyTableSubset(
        srcDb: SQLiteDatabase,
        dstDb: SQLiteDatabase,
        tableName: String,
        whereClause: String,
        whereArgs: Array<String>,
    ) {
        if (!tableExists(dstDb, tableName)) {
            val ddl = getCreateTableSql(srcDb, tableName) ?: return
            dstDb.execSQL(ddl)
        }
        val cols = getColumnNames(srcDb, tableName)
        if (cols.isEmpty()) return

        val quotedCols = cols.joinToString(", ") { quoteId(it) }
        val placeholders = cols.joinToString(", ") { "?" }
        val insertStmt = dstDb.compileStatement(
            "INSERT OR IGNORE INTO ${quoteId(tableName)} ($quotedCols) VALUES ($placeholders)",
        )
        try {
            srcDb.rawQuery(
                "SELECT $quotedCols FROM ${quoteId(tableName)} WHERE $whereClause",
                whereArgs,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    insertStmt.clearBindings()
                    for (i in cols.indices) {
                        val bindIdx = i + 1
                        when (cursor.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> insertStmt.bindNull(bindIdx)
                            Cursor.FIELD_TYPE_INTEGER -> insertStmt.bindLong(bindIdx, cursor.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> insertStmt.bindDouble(bindIdx, cursor.getDouble(i))
                            Cursor.FIELD_TYPE_STRING -> insertStmt.bindString(bindIdx, cursor.getString(i))
                            Cursor.FIELD_TYPE_BLOB -> insertStmt.bindBlob(bindIdx, cursor.getBlob(i))
                        }
                    }
                    insertStmt.executeInsert()
                }
            }
        } finally {
            insertStmt.close()
        }
    }

    private fun columnInfos(db: SQLiteDatabase, table: String): List<ColumnInfo> {
        val out = mutableListOf<ColumnInfo>()
        db.rawQuery("PRAGMA table_info(${quoteId(table)})", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            val typeIdx = c.getColumnIndex("type")
            val pkIdx = c.getColumnIndex("pk")
            while (c.moveToNext()) {
                val name = if (nameIdx >= 0) c.getString(nameIdx) else null
                if (name != null) {
                    out.add(
                        ColumnInfo(
                            name = name,
                            type = if (typeIdx >= 0 && !c.isNull(typeIdx)) c.getString(typeIdx) else "",
                            pk = if (pkIdx >= 0) c.getInt(pkIdx) else 0,
                        ),
                    )
                }
            }
        }
        return out
    }

    private fun quoteId(name: String): String = "\"${name.replace("\"", "\"\"")}\""

    private fun quoteCursor(cursor: String): String = if (cursor == "rowid") "rowid" else quoteId(cursor)

    private fun tableExists(db: SQLiteDatabase, name: String): Boolean {
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(name),
        ).use { return it.moveToFirst() }
    }

    private fun getCreateTableSql(db: SQLiteDatabase, name: String): String? {
        db.rawQuery(
            "SELECT sql FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(name),
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    private fun getColumnNames(db: SQLiteDatabase, tableName: String): List<String> =
        columnInfos(db, tableName).map { it.name }
}
