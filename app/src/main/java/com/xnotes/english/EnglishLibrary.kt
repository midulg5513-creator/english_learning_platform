package com.xnotes.english

import android.content.Context
import com.xnotes.platform.PdfExports
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.security.MessageDigest

data class StudyRange(val startPage: Int, val start: Int, val endPage: Int, val end: Int)
data class StudyNote(val id: String, val uri: String, val range: StudyRange, val quote: String)
data class StudySource(val uri: String, val range: StudyRange, val quote: String)

internal class EnglishLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("english-library", Context.MODE_PRIVATE)

    fun material(uri: String): String = synchronized(lock) {
        val key = PdfExports.keyOf(uri)
        prefs.all.entries.firstOrNull { (id, old) ->
            id.startsWith("material:") && old is String && PdfExports.keyOf(old) == key
        }?.key?.substringAfter(':') ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("material:$it", uri).apply()
        }
    }

    fun add(id: String, material: String, uri: String, range: StudyRange, quote: String) = synchronized(lock) {
        val data = JSONObject().put("material", material).put("uri", uri)
            .put("page", range.startPage).put("start", range.start)
            .put("endPage", range.endPage).put("end", range.end).put("quote", quote)
        prefs.edit().putString("note:$id", data.toString()).apply()
    }

    private fun range(data: JSONObject) = StudyRange(
        data.getInt("page"), data.getInt("start"), data.getInt("endPage"), data.getInt("end"),
    )

    fun notes(material: String): List<StudyNote> = prefs.all.mapNotNull { (key, value) ->
        if (!key.startsWith("note:") || value !is String) return@mapNotNull null
        runCatching {
            val data = JSONObject(value)
            if (data.getString("material") != material) null else StudyNote(
                key.substringAfter(':'), data.getString("uri"), range(data), data.getString("quote"),
            )
        }.getOrNull()
    }.filter { it.uri.isNotEmpty() }.sortedWith(compareBy({ it.range.startPage }, { it.range.start }))

    fun source(id: String): StudySource? = runCatching {
        val data = JSONObject(prefs.getString("note:$id", null) ?: return null)
        val uri = prefs.getString("material:${data.getString("material")}", null) ?: return null
        StudySource(uri, range(data), data.getString("quote"))
    }.getOrNull()

    fun attach(id: String, uri: String) = synchronized(lock) {
        val key = "note:$id"
        val data = prefs.getString(key, null)?.let(::JSONObject) ?: return@synchronized
        prefs.edit().putString(key, data.put("uri", uri).toString()).apply()
    }

    fun session(source: StudySource, generalNotes: Boolean = false): String {
        val key = "${material(source.uri)}:${source.range}:${source.quote}"
        return hash(if (generalNotes) "general:$key" else key)
    }

    fun noteSession(uri: String?, quote: String): String =
        if (quote.isBlank()) "general" else hash("note:${uri?.let(::material).orEmpty()}:$quote")

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    fun position(material: String): Int = prefs.getInt("position:$material", 0)
    fun savePosition(material: String, offset: Int) {
        prefs.edit().putInt("position:$material", offset).apply()
    }

    fun moved(follow: (String) -> String?) = synchronized(lock) {
        val edit = prefs.edit()
        for ((key, value) in prefs.all) {
            if (value !is String) continue
            if (key.startsWith("material:")) {
                follow(value)?.let { edit.putString(key, it) }
            } else if (key.startsWith("note:")) {
                runCatching {
                    val data = JSONObject(value)
                    follow(data.getString("uri"))?.let { edit.putString(key, data.put("uri", it).toString()) }
                }
            }
        }
        edit.apply()
    }

    fun turns(session: String): List<EnglishAiTurn> = runCatching {
        val data = JSONArray(prefs.getString("conversation:$session", "[]"))
        List(data.length()) { index ->
            val turn = data.getJSONObject(index)
            val sections = turn.getJSONArray("sections")
            EnglishAiTurn(
                EnglishQuestion(turn.getString("kind"), turn.getString("question")),
                EnglishAiAnswer(List(sections.length()) { sectionIndex ->
                    val section = sections.getJSONObject(sectionIndex)
                    val lines = section.getJSONArray("lines")
                    EnglishAiSection(section.getString("title"), List(lines.length()) { lines.getString(it) })
                }, turn.optString("fallback")),
            )
        }
    }.getOrDefault(emptyList())

    fun saveTurns(session: String, turns: List<EnglishAiTurn>) {
        val key = "conversation:$session"
        val edit = prefs.edit()
        if (turns.isEmpty()) edit.remove(key) else edit.putString(key, JSONArray(turns.takeLast(6).map { turn ->
            JSONObject().put("kind", turn.question.kind).put("question", turn.question.text)
                .put("fallback", turn.answer.fallback).put("sections", JSONArray(turn.answer.sections.map {
                    JSONObject().put("title", it.title).put("lines", JSONArray(it.lines))
                }))
        }).toString())
        edit.apply()
    }

    companion object {
        private val lock = Any()
    }
}

internal fun joinPdfLines(text: String): String =
    text.replace(Regex("(?<=[A-Za-z])\\u00ad\\r?\\n(?=[a-z])"), "").trim()
