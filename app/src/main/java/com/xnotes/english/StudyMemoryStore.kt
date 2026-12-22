package com.xnotes.english

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

internal data class StudyMemorySession(
    val id: String,
    val materialId: String,
    val questionId: String,
    val taskType: String,
    val goal: String,
    val summary: String,
    val updatedAt: Long,
)

internal data class StudyLearningRecord(
    val id: String,
    val sessionId: String,
    val materialId: String,
    val type: String,
    val payload: String,
    val createdAt: Long,
)

internal object StudyMemoryKeys {
    fun sessionId(materialId: String, questionId: String, taskType: String): String =
        sha256(listOf(materialId, questionId, taskType).joinToString("\u0000"))

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}

internal class StudyMemoryStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext, "study-memory.db", null, 1,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE study_sessions(
                id TEXT PRIMARY KEY NOT NULL,
                material_id TEXT NOT NULL,
                question_id TEXT NOT NULL,
                task_type TEXT NOT NULL,
                goal TEXT NOT NULL DEFAULT '',
                summary TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE learning_records(
                id TEXT PRIMARY KEY NOT NULL,
                session_id TEXT NOT NULL,
                material_id TEXT NOT NULL,
                type TEXT NOT NULL,
                payload TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                FOREIGN KEY(session_id) REFERENCES study_sessions(id) ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX learning_records_session ON learning_records(session_id, created_at)")
        db.execSQL("CREATE TABLE user_profile(key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 1) onCreate(db)
    }

    fun upsertSession(
        materialId: String, questionId: String, taskType: String,
        goal: String = "", summary: String = "",
    ): String {
        val id = StudyMemoryKeys.sessionId(materialId, questionId, taskType)
        writableDatabase.insertWithOnConflict("study_sessions", null, ContentValues().apply {
            put("id", id); put("material_id", materialId); put("question_id", questionId)
            put("task_type", taskType); put("goal", goal.take(500)); put("summary", summary.take(4000))
            put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        return id
    }

    fun session(id: String): StudyMemorySession? = readableDatabase.query(
        "study_sessions", null, "id = ?", arrayOf(id), null, null, null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        StudyMemorySession(id, cursor.getString(cursor.getColumnIndexOrThrow("material_id")),
            cursor.getString(cursor.getColumnIndexOrThrow("question_id")),
            cursor.getString(cursor.getColumnIndexOrThrow("task_type")),
            cursor.getString(cursor.getColumnIndexOrThrow("goal")),
            cursor.getString(cursor.getColumnIndexOrThrow("summary")),
            cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")))
    }

    fun addRecord(sessionId: String, materialId: String, type: String, payload: String): String {
        val id = UUID.randomUUID().toString()
        writableDatabase.insertOrThrow("learning_records", null, ContentValues().apply {
            put("id", id); put("session_id", sessionId); put("material_id", materialId)
            put("type", type); put("payload", payload.take(32_000)); put("created_at", System.currentTimeMillis())
        })
        return id
    }

    fun saveSourceAnswer(sessionId: String, materialId: String, excerpts: List<StudyExcerpt>, answer: String) {
        val sources = JSONArray(excerpts.mapIndexed { index, excerpt ->
            JSONObject().put("id", index + 1).put("label", excerpt.label).put("text", excerpt.text)
                .put("page", excerpt.range.startPage).put("start", excerpt.range.start)
                .put("endPage", excerpt.range.endPage).put("end", excerpt.range.end)
                .put("documentUri", excerpt.documentUri)
        })
        addRecord(sessionId, materialId, "source_answer",
            JSONObject().put("answer", answer).put("sources", sources).toString())
    }

    fun records(sessionId: String): List<StudyLearningRecord> = readableDatabase.query(
        "learning_records", null, "session_id = ?", arrayOf(sessionId), null, null, "created_at ASC",
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(StudyLearningRecord(
                cursor.getString(cursor.getColumnIndexOrThrow("id")),
                cursor.getString(cursor.getColumnIndexOrThrow("session_id")),
                cursor.getString(cursor.getColumnIndexOrThrow("material_id")),
                cursor.getString(cursor.getColumnIndexOrThrow("type")),
                cursor.getString(cursor.getColumnIndexOrThrow("payload")),
                cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
            ))
        }
    }

    fun recordsForMaterial(materialId: String): List<StudyLearningRecord> = readableDatabase.query(
        "learning_records", null, "material_id = ?", arrayOf(materialId), null, null, "created_at DESC",
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(StudyLearningRecord(
                cursor.getString(cursor.getColumnIndexOrThrow("id")),
                cursor.getString(cursor.getColumnIndexOrThrow("session_id")),
                cursor.getString(cursor.getColumnIndexOrThrow("material_id")),
                cursor.getString(cursor.getColumnIndexOrThrow("type")),
                cursor.getString(cursor.getColumnIndexOrThrow("payload")),
                cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
            ))
        }
    }

    fun remapDocumentUris(follow: (String) -> String?) {
        val rows = readableDatabase.query("learning_records", arrayOf("id", "payload"),
            "type = ?", arrayOf("source_answer"), null, null, null)
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) } }
        val edit = writableDatabase.compileStatement("UPDATE learning_records SET payload = ? WHERE id = ?")
        writableDatabase.beginTransaction()
        try {
            rows.forEach { (id, payload) ->
                runCatching {
                    val data = JSONObject(payload)
                    val sources = data.optJSONArray("sources") ?: return@runCatching
                    for (index in 0 until sources.length()) {
                        val source = sources.optJSONObject(index) ?: continue
                        val uri = source.optString("documentUri")
                        if (uri.isNotBlank()) follow(uri)?.let { source.put("documentUri", it) }
                    }
                    edit.bindString(1, data.toString()); edit.bindString(2, id); edit.executeUpdateDelete()
                }
            }
            writableDatabase.setTransactionSuccessful()
        } finally { writableDatabase.endTransaction(); edit.close() }
    }

    fun saveProfile(key: String, value: String) {
        writableDatabase.insertWithOnConflict("user_profile", null,
            ContentValues().apply { put("key", key.take(80)); put("value", value.take(4000)) },
            SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun profile(key: String): String? = readableDatabase.query(
        "user_profile", arrayOf("value"), "key = ?", arrayOf(key), null, null, null,
    ).use { if (it.moveToFirst()) it.getString(0) else null }

    fun deleteSession(sessionId: String) {
        writableDatabase.delete("learning_records", "session_id = ?", arrayOf(sessionId))
        writableDatabase.delete("study_sessions", "id = ?", arrayOf(sessionId))
    }

    fun deleteMaterial(materialId: String) {
        writableDatabase.delete("learning_records", "material_id = ?", arrayOf(materialId))
        writableDatabase.delete("study_sessions", "material_id = ?", arrayOf(materialId))
    }

    fun clearAllMemory() {
        writableDatabase.delete("learning_records", null, null)
        writableDatabase.delete("study_sessions", null, null)
        writableDatabase.delete("user_profile", null, null)
    }
}
