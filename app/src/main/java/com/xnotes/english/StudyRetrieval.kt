package com.xnotes.english

import android.database.sqlite.SQLiteDatabase
import com.xnotes.core.search.SearchHit
import com.xnotes.core.search.SearchText
import com.xnotes.core.search.TypedText
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class StudyExcerpt(
    val label: String,
    val text: String,
    val range: StudyRange,
    val typedHit: SearchHit? = null,
    val documentUri: String? = null,
)

internal fun findTypedStudyHit(typed: List<TypedText>, page: Int, quote: String): SearchHit? {
    val needle = SearchText.of(quote).text.trim()
    if (needle.isEmpty()) return null
    var hit: SearchHit? = null
    for (item in typed) {
        val body = SearchText.of(item.source)
        var start = body.text.indexOf(needle)
        while (start >= 0) {
            if (item.pageOf(body.sourceStart(start)) == page) {
                if (hit != null) return null
                hit = SearchHit(page, item.target, body, start, start + needle.length)
            }
            start = body.text.indexOf(needle, start + 1)
        }
    }
    return hit
}

private val searchToken = Regex("[\\p{L}\\p{N}]+")
private val stopWords = setOf("a", "an", "the", "of", "in", "on", "is", "are", "was", "to", "for", "and",
    "what", "where", "when", "which", "how", "why", "does", "did", "about", "this", "that")

internal fun studySearchExpression(question: String): String = searchToken.findAll(question)
    .map { it.value.lowercase() }
    .filter { it.length in 2..80 && it !in stopWords }
    .distinct().take(16).joinToString(" OR ") { "\"$it\"" }

internal fun studyChunks(
    text: String,
    label: String,
    page: Int,
    sourceStart: (Int) -> Int,
    sourceEnd: (Int) -> Int,
): Sequence<StudyExcerpt> = sequence {
    var start = 0
    while (start < text.length) {
        val limit = (start + 1000).coerceAtMost(text.length)
        val paragraph = text.lastIndexOf("\n\n", limit - 1)
        val space = text.lastIndexOf(' ', limit - 1)
        var end = when {
            limit == text.length -> limit
            paragraph > start + 500 -> paragraph + 1
            space > start + 500 -> space + 1
            else -> limit
        }
        if (end < text.length && text[end].isLowSurrogate()) end++
        var from = start
        var to = end
        while (from < to && text[from].isWhitespace()) from++
        while (to > from && text[to - 1].isWhitespace()) to--
        if (from < to) {
            yield(StudyExcerpt(label, text.substring(from, to), StudyRange(page, sourceStart(from), page, sourceEnd(to))))
        }
        start = end
    }
}

internal suspend fun findStudyExcerpts(
    question: String,
    excerpts: Sequence<StudyExcerpt>,
): List<StudyExcerpt> = findStudyExcerpts(question) { emit -> excerpts.forEach(emit) }

internal suspend fun findStudyExcerpts(
    question: String,
    collect: ((StudyExcerpt) -> Unit) -> Unit,
): List<StudyExcerpt> = withContext(Dispatchers.IO) {
    val expression = studySearchExpression(question)
    if (expression.isEmpty()) return@withContext emptyList()
    val job = currentCoroutineContext()
    SQLiteDatabase.create(null).use { database ->
        // Android's platform SQLite supports FTS4 across the app's supported API levels.
        database.execSQL("CREATE VIRTUAL TABLE passages USING fts4(body, tokenize=unicode61)")
        val indexed = mutableListOf<StudyExcerpt>()
        database.compileStatement("INSERT INTO passages(body) VALUES (?)").use { insert ->
            database.beginTransaction()
            try {
                collect { excerpt ->
                    job.ensureActive()
                    insert.bindString(1, excerpt.text)
                    insert.executeInsert()
                    indexed.add(excerpt)
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
        rankedRows(database, expression, job::ensureActive).map { indexed[it.toInt() - 1] }
    }
}

internal suspend fun searchIndexedBook(
    cache: File,
    book: EnglishDocument,
    question: String,
): List<StudyExcerpt> = withContext(Dispatchers.IO) {
    val expression = studySearchExpression(question)
    if (expression.isEmpty()) return@withContext emptyList()
    val job = currentCoroutineContext()
    val revision = studyBookRevision(book)
    SQLiteDatabase.openOrCreateDatabase(cache, null).use { database ->
        database.execSQL("CREATE TABLE IF NOT EXISTS metadata (revision TEXT NOT NULL)")
        database.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS passages USING fts4(body, label, page, startOffset, endOffset, notindexed=label, notindexed=page, notindexed=startOffset, notindexed=endOffset, tokenize=unicode61)")
        database.beginTransaction()
        try {
            val cached = database.rawQuery("SELECT revision FROM metadata", null).use {
                it.moveToFirst() && it.getString(0) == revision
            }
            if (!cached) {
                database.delete("passages", null, null)
                database.delete("metadata", null, null)
                database.compileStatement("INSERT INTO passages(body, label, page, startOffset, endOffset) VALUES (?, ?, ?, ?, ?)").use { insert ->
                    for ((chapter, start) in book.chapterOffsets.withIndex()) {
                        job.ensureActive()
                        val end = book.chapterOffsets.getOrNull(chapter + 1) ?: book.text.length
                        val label = book.sections[chapter].title.ifBlank { "第 ${chapter + 1} 节" }
                        for (excerpt in studyChunks(book.text.substring(start, end), label, chapter, { start + it }, { start + it })) {
                            job.ensureActive()
                            insert.bindString(1, excerpt.text)
                            insert.bindString(2, excerpt.label)
                            insert.bindLong(3, chapter.toLong())
                            insert.bindLong(4, excerpt.range.start.toLong())
                            insert.bindLong(5, excerpt.range.end.toLong())
                            insert.executeInsert()
                        }
                    }
                }
                database.execSQL("INSERT INTO metadata(revision) VALUES (?)", arrayOf(revision))
            }
            val results = rankedRows(database, expression, job::ensureActive).mapNotNull { row ->
                database.rawQuery("SELECT body, label, page, startOffset, endOffset FROM passages WHERE rowid = ?", arrayOf(row.toString())).use {
                    if (!it.moveToFirst()) null else {
                        val chapter = it.getInt(2)
                        StudyExcerpt(it.getString(1), it.getString(0), StudyRange(chapter, it.getInt(3), chapter, it.getInt(4)))
                    }
                }
            }
            database.setTransactionSuccessful()
            results
        } finally {
            database.endTransaction()
        }
    }
}

internal fun studyBookRevision(book: EnglishDocument): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun add(value: String) {
        digest.update(value.length.toString().toByteArray())
        digest.update(0)
        digest.update(value.toByteArray())
    }
    for (section in book.sections) {
        add(section.title)
        add(section.text)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal suspend fun searchIndexedLibrary(
    cache: File,
    question: String,
    visit: ((String, String, String?, ((StudyExcerpt) -> Unit) -> Boolean) -> Unit) -> Unit,
): List<StudyExcerpt> = withContext(Dispatchers.IO) {
    val expression = studySearchExpression(question)
    if (expression.isEmpty()) return@withContext emptyList()
    val job = currentCoroutineContext()
    SQLiteDatabase.openOrCreateDatabase(cache, null).use { database ->
        database.execSQL("CREATE TABLE IF NOT EXISTS materials (uri TEXT PRIMARY KEY, revision TEXT NOT NULL)")
        database.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS passages USING fts4(body, label, page, first, last, uri, notindexed=label, notindexed=page, notindexed=first, notindexed=last, notindexed=uri, tokenize=unicode61)")
        database.execSQL("CREATE TABLE IF NOT EXISTS locations (uri TEXT NOT NULL, passage INTEGER PRIMARY KEY)")
        database.execSQL("CREATE INDEX IF NOT EXISTS locations_by_uri ON locations(uri)")
        database.execSQL("CREATE TEMP TABLE seen (uri TEXT PRIMARY KEY)")
        database.beginTransaction()
        try {
            database.compileStatement("INSERT INTO passages(body,label,page,first,last,uri) VALUES (?,?,?,?,?,?)").use { insert ->
                visit { uri, path, stamp, read ->
                    job.ensureActive()
                    database.execSQL("INSERT OR IGNORE INTO seen VALUES (?)", arrayOf(uri))
                    val revision = stamp?.let { "$it:$path" }
                    val current = database.rawQuery("SELECT revision FROM materials WHERE uri = ?", arrayOf(uri)).use {
                        it.moveToFirst() && it.getString(0) == revision
                    }
                    if (!current) {
                        database.execSQL("DELETE FROM passages WHERE rowid IN (SELECT passage FROM locations WHERE uri = ?)", arrayOf(uri))
                        database.delete("locations", "uri = ?", arrayOf(uri))
                        database.delete("materials", "uri = ?", arrayOf(uri))
                        val readSuccessfully = read { excerpt ->
                            job.ensureActive()
                            insert.bindString(1, excerpt.text)
                            insert.bindString(2, excerpt.label)
                            insert.bindLong(3, excerpt.range.startPage.toLong())
                            insert.bindLong(4, excerpt.range.start.toLong())
                            insert.bindLong(5, excerpt.range.end.toLong())
                            insert.bindString(6, uri)
                            val row = insert.executeInsert()
                            database.execSQL("INSERT INTO locations VALUES (?,?)", arrayOf<Any>(uri, row))
                        }
                        if (readSuccessfully && revision != null) {
                            database.execSQL("INSERT INTO materials VALUES (?,?)", arrayOf(uri, revision))
                        }
                    }
                }
            }
            job.ensureActive()
            database.execSQL("DELETE FROM passages WHERE rowid IN (SELECT passage FROM locations WHERE uri NOT IN (SELECT uri FROM seen))")
            database.execSQL("DELETE FROM locations WHERE uri NOT IN (SELECT uri FROM seen)")
            database.execSQL("DELETE FROM materials WHERE uri NOT IN (SELECT uri FROM seen)")
            val results = rankedRows(database, expression, job::ensureActive).mapNotNull { row ->
                database.rawQuery("SELECT body,label,page,first,last,uri FROM passages WHERE rowid = ?", arrayOf(row.toString())).use {
                    if (!it.moveToFirst()) null else {
                        val page = it.getInt(2)
                        StudyExcerpt(it.getString(1), it.getString(0), StudyRange(page, it.getInt(3), page, it.getInt(4)),
                            documentUri = it.getString(5))
                    }
                }
            }
            database.setTransactionSuccessful()
            results
        } finally {
            database.endTransaction()
        }
    }
}

private fun rankedRows(database: SQLiteDatabase, expression: String, checkCancellation: () -> Unit): List<Long> =
    database.rawQuery("SELECT rowid, matchinfo(passages, 'pcx') FROM passages WHERE body MATCH ?", arrayOf(expression)).use { cursor ->
        val ranked = ArrayList<Pair<Long, Int>>(5)
        while (cursor.moveToNext()) {
            checkCancellation()
            val info = java.nio.ByteBuffer.wrap(cursor.getBlob(1)).order(java.nio.ByteOrder.nativeOrder()).asIntBuffer()
            val score = (0 until info[0]).count { info[2 + 3 * it * info[1]] > 0 }
            val row = cursor.getLong(0)
            val position = ranked.indexOfFirst { (existingRow, existingScore) ->
                score > existingScore || (score == existingScore && row < existingRow)
            }.let { if (it < 0) ranked.size else it }
            if (position < 4) {
                ranked.add(position, row to score)
                if (ranked.size > 4) ranked.removeAt(4)
            }
        }
        ranked.map { it.first }
    }
