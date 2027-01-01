package com.mobulum.dawarichcartracker.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class QueuedPoint(
    val id: Long,
    val payloadJson: String,
    val createdAtMs: Long,
)

class PointQueueDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_NAME (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_PAYLOAD TEXT NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_pending_created ON $TABLE_NAME ($COL_CREATED_AT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // No schema migrations yet.
    }

    @Synchronized
    fun enqueue(payloadJson: String, createdAtMs: Long = System.currentTimeMillis()): Int {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_PAYLOAD, payloadJson)
            put(COL_CREATED_AT, createdAtMs)
        }
        db.insert(TABLE_NAME, null, values)

        val currentCount = countInternal(db)
        if (currentCount > MAX_POINTS) {
            db.execSQL(
                """
                DELETE FROM $TABLE_NAME
                WHERE $COL_ID IN (
                    SELECT $COL_ID FROM $TABLE_NAME
                    ORDER BY $COL_ID ASC
                    LIMIT $PRUNE_BATCH
                )
                """.trimIndent(),
            )
            return countInternal(db)
        }
        return currentCount
    }

    @Synchronized
    fun peekBatch(limit: Int = 100): List<QueuedPoint> {
        val db = readableDatabase
        val result = ArrayList<QueuedPoint>()
        db.rawQuery(
            "SELECT $COL_ID, $COL_PAYLOAD, $COL_CREATED_AT FROM $TABLE_NAME ORDER BY $COL_ID ASC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    QueuedPoint(
                        id = cursor.getLong(0),
                        payloadJson = cursor.getString(1),
                        createdAtMs = cursor.getLong(2),
                    ),
                )
            }
        }
        return result
    }

    @Synchronized
    fun deleteByIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val placeholders = ids.joinToString(",") { "?" }
            val args = ids.map { it.toString() }.toTypedArray()
            db.delete(TABLE_NAME, "$COL_ID IN ($placeholders)", args)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun count(): Int = countInternal(readableDatabase)

    @Synchronized
    fun clear() {
        writableDatabase.delete(TABLE_NAME, null, null)
    }

    private fun countInternal(db: SQLiteDatabase): Int {
        db.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    companion object {
        private const val DB_NAME = "dawarich_queue.db"
        private const val DB_VERSION = 1
        private const val TABLE_NAME = "pending_points"
        private const val COL_ID = "id"
        private const val COL_PAYLOAD = "payload_json"
        private const val COL_CREATED_AT = "created_at_ms"

        const val MAX_POINTS = 100_000
        const val PRUNE_BATCH = 1_000

        @Volatile
        private var instance: PointQueueDb? = null

        fun getInstance(context: Context): PointQueueDb =
            instance ?: synchronized(this) {
                instance ?: PointQueueDb(context.applicationContext).also { instance = it }
            }
    }
}
