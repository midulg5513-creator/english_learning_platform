package com.xnotes.english

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal data class VocabularyCard(
    val word: String,
    val definition: String,
    val quote: String,
    val example: String,
    val note: String,
    val stage: Int,
    val source: StudySource?,
)

internal class StudyVocabulary(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "study_vocabulary.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE cards (
            word TEXT PRIMARY KEY NOT NULL, definition TEXT NOT NULL, quote TEXT NOT NULL,
            note TEXT NOT NULL DEFAULT '', example TEXT NOT NULL DEFAULT '',
            due INTEGER NOT NULL, stage INTEGER NOT NULL DEFAULT 0,
            source TEXT, firstPage INTEGER, firstOffset INTEGER, lastPage INTEGER, lastOffset INTEGER
        )""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE cards ADD COLUMN example TEXT NOT NULL DEFAULT ''")
    }

    fun add(entry: EnglishDictionaryEntry, source: StudySource?, quote: String, example: String): Boolean {
        val values = ContentValues().apply {
            put("word", entry.word)
            put("definition", listOf(entry.translation, entry.definition).filter(String::isNotBlank).joinToString("\n\n"))
            put("quote", quote)
            put("example", example)
            put("due", System.currentTimeMillis())
            source?.let {
                put("source", EnglishLibrary(appContext).material(it.uri))
                put("firstPage", it.range.startPage)
                put("firstOffset", it.range.start)
                put("lastPage", it.range.endPage)
                put("lastOffset", it.range.end)
            }
        }
        val db = writableDatabase
        if (db.insertWithOnConflict("cards", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L) return true
        if (source != null) {
            values.remove("word")
            values.remove("definition")
            values.remove("due")
            db.update("cards", values, "word = ? AND source IS NULL AND quote = ''", arrayOf(entry.word))
        }
        return false
    }

    fun next(): VocabularyCard? = readableDatabase.rawQuery(
        """SELECT word, definition, quote, note, stage, source, firstPage, firstOffset, lastPage, lastOffset, example
            FROM cards WHERE due <= ? ORDER BY due, word LIMIT 1""",
        arrayOf(System.currentTimeMillis().toString()),
    ).use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val quote = cursor.getString(2)
        val source = cursor.getString(5)?.let { EnglishLibrary(appContext).materialUri(it) }?.let {
            StudySource(it, StudyRange(cursor.getInt(6), cursor.getInt(7), cursor.getInt(8), cursor.getInt(9)), quote)
        }
        VocabularyCard(cursor.getString(0), cursor.getString(1), quote, cursor.getString(10),
            cursor.getString(3), cursor.getInt(4), source)
    }

    fun review(card: VocabularyCard, remembered: Boolean, note: String) {
        val now = System.currentTimeMillis()
        val (stage, due) = vocabularySchedule(card.stage, remembered, now)
        val values = ContentValues().apply {
            put("stage", stage)
            put("due", due)
            put("note", note)
        }
        writableDatabase.update("cards", values, "word = ?", arrayOf(card.word))
    }

    private val appContext = context.applicationContext
}

internal fun vocabularySchedule(stage: Int, remembered: Boolean, now: Long): Pair<Int, Long> {
    if (!remembered) return 0 to now + 10 * 60_000L
    val intervals = intArrayOf(1, 3, 7, 14, 30)
    val index = stage.coerceIn(intervals.indices)
    return (index + 1).coerceAtMost(intervals.lastIndex) to now + intervals[index] * 86_400_000L
}
