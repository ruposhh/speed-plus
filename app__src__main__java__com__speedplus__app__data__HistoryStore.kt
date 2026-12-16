package com.speedplus.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One saved result. Numbers are real measurements; a null means it was not measured. */
data class HistoryRecord(
    val id: Long,
    val timeMs: Long,
    val kind: String,
    val transport: String,
    val title: String,
    val detail: String,
    val downMbps: Double?,
    val upMbps: Double?,
    val latencyMs: Double?
)

/**
 * Local history on this phone only. Nothing is uploaded.
 * Only the summary of each finished test is saved: no DNS names, no browsing data.
 */
class HistoryStore private constructor(context: Context) :
    SQLiteOpenHelper(context, "history.db", null, 1) {

    private val prefs = context.getSharedPreferences("speedplus_settings", Context.MODE_PRIVATE)

    /** Whether finished tests are saved. On by default. */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_SAVE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SAVE, value).apply()
        }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE records (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "time_ms INTEGER NOT NULL, " +
                "kind TEXT NOT NULL, " +
                "transport TEXT NOT NULL, " +
                "title TEXT NOT NULL, " +
                "detail TEXT NOT NULL, " +
                "down_mbps REAL, " +
                "up_mbps REAL, " +
                "latency_ms REAL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Does nothing when saving is switched off. A storage problem never breaks a test. */
    suspend fun add(r: HistoryRecord) {
        if (!enabled) return
        withContext(Dispatchers.IO) {
            try {
                val db = writableDatabase
                val v = ContentValues()
                v.put("time_ms", r.timeMs)
                v.put("kind", r.kind)
                v.put("transport", r.transport)
                v.put("title", r.title)
                v.put("detail", r.detail)
                v.put("down_mbps", r.downMbps)
                v.put("up_mbps", r.upMbps)
                v.put("latency_ms", r.latencyMs)
                db.insert("records", null, v)
                // Keep the newest entries only.
                db.execSQL(
                    "DELETE FROM records WHERE id NOT IN " +
                        "(SELECT id FROM records ORDER BY id DESC LIMIT $MAX_ROWS)"
                )
            } catch (e: Exception) {
                // Ignored on purpose.
            }
        }
    }

    suspend fun all(): List<HistoryRecord> = withContext(Dispatchers.IO) {
        val out = ArrayList<HistoryRecord>()
        try {
            readableDatabase.query(
                "records", null, null, null, null, null, "id DESC", MAX_ROWS.toString()
            ).use { c ->
                val iId = c.getColumnIndexOrThrow("id")
                val iTime = c.getColumnIndexOrThrow("time_ms")
                val iKind = c.getColumnIndexOrThrow("kind")
                val iTr = c.getColumnIndexOrThrow("transport")
                val iTitle = c.getColumnIndexOrThrow("title")
                val iDetail = c.getColumnIndexOrThrow("detail")
                val iDown = c.getColumnIndexOrThrow("down_mbps")
                val iUp = c.getColumnIndexOrThrow("up_mbps")
                val iLat = c.getColumnIndexOrThrow("latency_ms")
                while (c.moveToNext()) {
                    out.add(
                        HistoryRecord(
                            id = c.getLong(iId),
                            timeMs = c.getLong(iTime),
                            kind = c.getString(iKind),
                            transport = c.getString(iTr),
                            title = c.getString(iTitle),
                            detail = c.getString(iDetail),
                            downMbps = if (c.isNull(iDown)) null else c.getDouble(iDown),
                            upMbps = if (c.isNull(iUp)) null else c.getDouble(iUp),
                            latencyMs = if (c.isNull(iLat)) null else c.getDouble(iLat)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // Return what was read.
        }
        out
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        try {
            writableDatabase.execSQL("DELETE FROM records")
        } catch (e: Exception) {
            // Ignored on purpose.
        }
    }

    companion object {
        private const val KEY_SAVE = "save_history"
        private const val MAX_ROWS = 500

        @Volatile
        private var instance: HistoryStore? = null

        fun get(context: Context): HistoryStore =
            instance ?: synchronized(this) {
                instance ?: HistoryStore(context.applicationContext).also { instance = it }
            }
    }
}
