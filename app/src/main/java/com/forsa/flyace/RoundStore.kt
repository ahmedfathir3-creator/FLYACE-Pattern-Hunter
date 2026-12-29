package com.forsa.flyace

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class RoundRecord(val id: Long, val multiplier: Double, val capturedAt: Long, val rawText: String)

class RoundStore(context: Context) : SQLiteOpenHelper(context, "flyace_history.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE rounds (id INTEGER PRIMARY KEY AUTOINCREMENT, multiplier REAL NOT NULL, captured_at INTEGER NOT NULL, raw_text TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_rounds_time ON rounds(captured_at)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    @Synchronized fun insert(multiplier: Double, rawText: String): Boolean {
        val now = System.currentTimeMillis()
        val cursor = readableDatabase.rawQuery("SELECT captured_at FROM rounds WHERE ABS(multiplier - ?) < 0.0001 ORDER BY captured_at DESC LIMIT 1", arrayOf(multiplier.toString()))
        val recent = cursor.use { if (it.moveToFirst()) it.getLong(0) else 0L }
        if (recent > 0 && now - recent < 7000L) return false
        val values = ContentValues().apply {
            put("multiplier", multiplier); put("captured_at", now); put("raw_text", rawText.take(500))
        }
        return writableDatabase.insert("rounds", null, values) != -1L
    }
    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM rounds", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    fun latest(limit: Int = 30): List<RoundRecord> {
        val out = mutableListOf<RoundRecord>()
        readableDatabase.rawQuery("SELECT id,multiplier,captured_at,raw_text FROM rounds ORDER BY captured_at DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(RoundRecord(c.getLong(0), c.getDouble(1), c.getLong(2), c.getString(3)))
        }
        return out
    }
}
