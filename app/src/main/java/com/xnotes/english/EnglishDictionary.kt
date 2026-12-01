package com.xnotes.english

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.InputStream
import java.io.PushbackReader
import java.io.Reader
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class EnglishDictionaryEntry(
    val word: String,
    val phonetic: String,
    val definition: String,
    val translation: String,
    val partOfSpeech: String,
) {
    fun noteMarkdown(): String {
        val heading = listOf(word, phonetic, partOfSpeech).filter(String::isNotBlank).joinToString(" · ")
        return listOf("## $heading", translation, definition).filter(String::isNotBlank).joinToString("\n\n")
    }
}

internal data class EnglishDictionaryMatch(
    val entry: EnglishDictionaryEntry,
    val relatedBaseForm: String? = null,
)

internal class EnglishDictionary(context: Context) {
    private val appContext = context.applicationContext
    private val starter by lazy {
        appContext.assets.open("study-dictionary.csv").bufferedReader().use { readStarterDictionary(it) }
    }

    fun entryCount(): Int = withDatabase { database ->
        database.rawQuery("SELECT COUNT(*) FROM entries", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun lookup(term: String): EnglishDictionaryMatch? = withDatabase { database ->
        findDictionaryMatch(term) { candidate ->
            database.rawQuery(
                "SELECT word, phonetic, definition, translation, pos FROM entries WHERE word = ? LIMIT 1",
                arrayOf(candidate),
            ).use { cursor ->
                if (!cursor.moveToFirst()) null else EnglishDictionaryEntry(
                    word = cursor.getString(0),
                    phonetic = cursor.getString(1).orEmpty(),
                    definition = cursor.getString(2).orEmpty(),
                    translation = cursor.getString(3).orEmpty(),
                    partOfSpeech = cursor.getString(4).orEmpty(),
                )
            } ?: starter[candidate]
        }
    }

    fun starterCount(): Int = starter.size

    suspend fun importCsv(input: InputStream): Int {
        val jobContext = currentCoroutineContext()
        return input.bufferedReader(Charsets.UTF_8).use { importCsv(it, jobContext::ensureActive) }
    }

    private fun importCsv(reader: Reader, checkCancellation: () -> Unit): Int = withDatabase { database ->
        val csv = DictionaryCsvReader(reader)
        val header = csv.readRow() ?: error("CSV 文件为空")
        val columns = DictionaryCsvColumns.fromHeader(header)
        val statement = database.compileStatement(
            "INSERT OR REPLACE INTO entries(word, phonetic, definition, translation, pos) VALUES (?, ?, ?, ?, ?)",
        )
        database.beginTransaction()
        try {
            database.delete("entries", null, null)
            var imported = 0
            while (true) {
                checkCancellation()
                val row = csv.readRow() ?: break
                val entry = columns.decode(row) ?: continue
                statement.bindString(1, entry.word)
                statement.bindString(2, entry.phonetic)
                statement.bindString(3, entry.definition)
                statement.bindString(4, entry.translation)
                statement.bindString(5, entry.partOfSpeech)
                statement.executeInsert()
                statement.clearBindings()
                imported += 1
            }
            require(imported > 0) { "CSV 中没有可导入的词条" }
            val count = database.rawQuery("SELECT COUNT(*) FROM entries", null).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
            database.setTransactionSuccessful()
            count
        } finally {
            statement.close()
            database.endTransaction()
        }
    }

    private fun <T> withDatabase(action: (SQLiteDatabase) -> T): T {
        val database = appContext.openOrCreateDatabase(DATABASE_NAME, Context.MODE_PRIVATE, null)
        try {
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS entries (" +
                    "word TEXT NOT NULL PRIMARY KEY COLLATE NOCASE," +
                    "phonetic TEXT NOT NULL DEFAULT ''," +
                    "definition TEXT NOT NULL DEFAULT ''," +
                    "translation TEXT NOT NULL DEFAULT ''," +
                    "pos TEXT NOT NULL DEFAULT ''" +
                    ")",
            )
            return action(database)
        } finally {
            database.close()
        }
    }

    companion object {
        private const val DATABASE_NAME = "english_dictionary.db"
    }
}

internal fun findDictionaryMatch(
    term: String,
    lookup: (String) -> EnglishDictionaryEntry?,
): EnglishDictionaryMatch? {
    val candidates = dictionaryLookupCandidates(term)
    val entry = candidates.firstNotNullOfOrNull(lookup) ?: return null
    val relatedBaseForm = irregularLemmas[entry.word]?.takeIf {
        entry.word == candidates.first() && lookup(it) != null
    }
    return EnglishDictionaryMatch(entry, relatedBaseForm)
}

internal fun readStarterDictionary(reader: Reader): Map<String, EnglishDictionaryEntry> {
    val csv = DictionaryCsvReader(reader)
    val columns = DictionaryCsvColumns.fromHeader(checkNotNull(csv.readRow()))
    return generateSequence(csv::readRow).mapNotNull(columns::decode).associateBy { it.word }
}

internal data class DictionaryCsvColumns(
    val word: Int,
    val phonetic: Int,
    val definition: Int,
    val translation: Int,
    val partOfSpeech: Int,
) {
    fun decode(row: List<String>): EnglishDictionaryEntry? {
        fun value(index: Int, limit: Int): String =
            row.getOrNull(index).orEmpty().trim().take(limit)

        val wordValue = normalizeDictionaryTerm(value(word, 256))
        val definitionValue = value(definition, 16_000).replace("\\n", "\n")
        val translationValue = value(translation, 16_000).replace("\\n", "\n")
        if (wordValue.isBlank() || (definitionValue.isBlank() && translationValue.isBlank())) return null
        return EnglishDictionaryEntry(
            word = wordValue,
            phonetic = value(phonetic, 256),
            definition = definitionValue,
            translation = translationValue,
            partOfSpeech = value(partOfSpeech, 256),
        )
    }

    companion object {
        fun fromHeader(header: List<String>): DictionaryCsvColumns {
            val indexes = header.mapIndexed { index, name ->
                name.trim().removePrefix("\uFEFF").lowercase(Locale.ROOT) to index
            }.toMap()
            val word = indexes["word"] ?: error("CSV 缺少 word 列")
            require(indexes.containsKey("translation") || indexes.containsKey("definition")) {
                "CSV 需要 translation 或 definition 列"
            }
            return DictionaryCsvColumns(
                word = word,
                phonetic = indexes["phonetic"] ?: -1,
                definition = indexes["definition"] ?: -1,
                translation = indexes["translation"] ?: -1,
                partOfSpeech = indexes["pos"] ?: -1,
            )
        }
    }
}

internal class DictionaryCsvReader(reader: Reader) {
    private val input = PushbackReader(reader, 1).apply {
        val first = read()
        if (first >= 0 && first != '\uFEFF'.code) unread(first)
    }

    fun readRow(): List<String>? {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var afterQuote = false
        var sawInput = false

        while (true) {
            val code = input.read()
            if (code < 0) {
                if (quoted) error("CSV 字段的引号没有闭合")
                if (!sawInput && fields.isEmpty() && field.isEmpty()) return null
                fields += field.toString()
                return fields
            }

            sawInput = true
            val character = code.toChar()
            if (quoted) {
                if (character == '"') {
                    val next = input.read()
                    if (next == '"'.code) {
                        field.append('"')
                    } else {
                        quoted = false
                        afterQuote = true
                        if (next >= 0) input.unread(next)
                    }
                } else {
                    field.append(character)
                }
            } else when {
                character == ',' -> {
                    fields += field.toString()
                    field.setLength(0)
                    afterQuote = false
                }
                character == '\n' || character == '\r' -> {
                    if (character == '\r') {
                        val next = input.read()
                        if (next >= 0 && next != '\n'.code) input.unread(next)
                    }
                    fields += field.toString()
                    return fields
                }
                afterQuote && character.isWhitespace() -> Unit
                afterQuote -> error("CSV 引号后出现了意外字符")
                character == '"' && field.isEmpty() -> quoted = true
                else -> field.append(character)
            }
            require(field.length <= MAX_FIELD_LENGTH) { "CSV 字段超过大小限制" }
            require(fields.size <= 64) { "CSV 列数超过限制" }
        }
    }

    companion object {
        private const val MAX_FIELD_LENGTH = 128_000
    }
}

private val dictionarySpace = Regex("[\\s\\p{Z}]+")
private val dictionaryTermPattern = Regex("[A-Za-z]+(?:['-][A-Za-z]+)*(?: [A-Za-z]+(?:['-][A-Za-z]+)*){0,7}")

internal fun normalizeDictionaryTerm(term: String): String = term
    .replace('’', '\'')
    .trim()
    .lowercase(Locale.ROOT)
    .replace(dictionarySpace, " ")

internal fun dictionaryStudyTerm(selection: String): String? {
    if (selection.length > 128 || '\n' in selection || '\r' in selection) return null
    val normalized = normalizeDictionaryTerm(selection.trim().trim('"', '\'', '“', '”', '‘', '’', ',', '.', '!', '?', ';', ':', '(', ')'))
    return normalized.takeIf(dictionaryTermPattern::matches)
}

internal fun dictionaryLookupCandidates(term: String): List<String> {
    val word = normalizeDictionaryTerm(term)
    if (word.isBlank()) return emptyList()
    val candidates = linkedSetOf(word)
    irregularLemmas[word]?.let(candidates::add)

    if (' ' in word) return candidates.toList()
    if (word.endsWith("ies") && word.length > 4) candidates += word.dropLast(3) + "y"
    if (word.endsWith("ing") && word.length > 5) {
        val stem = word.dropLast(3)
        candidates += stem
        candidates += "${stem}e"
        if (stem.length > 2 && stem.last() == stem[stem.lastIndex - 1]) candidates += stem.dropLast(1)
    }
    if (word.endsWith("ed") && word.length > 4) {
        val stem = word.dropLast(2)
        candidates += stem
        candidates += "${stem}e"
        if (stem.length > 2 && stem.last() == stem[stem.lastIndex - 1]) candidates += stem.dropLast(1)
    }
    if (word.endsWith("es") && word.length > 4) candidates += word.dropLast(2)
    if (word.endsWith('s') && word.length > 3) candidates += word.dropLast(1)
    return candidates.toList()
}

private val irregularLemmas = mapOf(
    "am" to "be", "are" to "be", "is" to "be", "was" to "be", "were" to "be", "been" to "be",
    "did" to "do", "does" to "do", "done" to "do", "had" to "have", "has" to "have",
    "went" to "go", "gone" to "go", "got" to "get", "gotten" to "get", "made" to "make",
    "saw" to "see", "seen" to "see", "took" to "take", "taken" to "take", "came" to "come",
    "ran" to "run", "wrote" to "write", "written" to "write", "thought" to "think",
    "bought" to "buy", "brought" to "bring", "spoke" to "speak", "spoken" to "speak",
)
