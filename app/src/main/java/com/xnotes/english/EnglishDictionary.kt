package com.xnotes.english

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.InputStream
import java.io.PushbackReader
import java.io.Reader
import java.util.zip.ZipInputStream
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class EnglishDictionaryEntry(
    val word: String,
    val phonetic: String,
    val definition: String,
    val translation: String,
    val partOfSpeech: String,
    val collinsStars: Int = 0,
    val oxford3000: Boolean = false,
    val tags: String = "",
    val bncRank: Int = 0,
    val frequencyRank: Int = 0,
) {
    fun noteMarkdown(): String {
        val heading = listOf(word, phonetic, partOfSpeech).filter(String::isNotBlank).joinToString(" · ")
        return listOf("## $heading", translation, definition).filter(String::isNotBlank).joinToString("\n\n")
    }
}

internal data class DictionarySense(val partOfSpeech: String, val translation: String, val definition: String)

internal fun dictionarySenses(entry: EnglishDictionaryEntry): List<DictionarySense> {
    fun lines(value: String) = value.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    fun splitPos(value: String): Pair<String, String> {
        val match = Regex("^((?:\\[[^]]{1,18}]|[A-Za-z]{1,5}\\.?))\\s+(.+)$").matchEntire(value)
            ?: return "" to value
        return match.groupValues[1].trimEnd('.') to match.groupValues[2].trim()
    }
    val definitions = lines(entry.definition).map(::splitPos)
    val translations = lines(entry.translation).map(::splitPos)
    return (0 until maxOf(definitions.size, translations.size)).map { index ->
        val definition = definitions.getOrNull(index) ?: ("" to "")
        val translation = translations.getOrNull(index) ?: ("" to "")
        DictionarySense(
            translation.first.ifBlank { definition.first }.ifBlank { entry.partOfSpeech },
            translation.second,
            definition.second,
        )
    }.filter { it.translation.isNotBlank() || it.definition.isNotBlank() }
}

internal data class EnglishDictionaryMatch(
    val entry: EnglishDictionaryEntry,
    val relatedBaseForm: String? = null,
)

internal data class DictionaryPack(val id: Long, val name: String?, val count: Int, val enabled: Boolean)

internal fun dictionaryCsvInput(input: InputStream, fileName: String): InputStream {
    if (fileName.endsWith(".zip", ignoreCase = true)) {
        val archive = ZipInputStream(input)
        var entry = archive.nextEntry
        while (entry != null && (entry.isDirectory || !entry.name.endsWith(".csv", ignoreCase = true))) {
            entry = archive.nextEntry
        }
        if (entry == null) {
            archive.close()
            error("压缩包中没有 CSV 词库文件")
        }
        return archive
    }
    if (!fileName.endsWith(".csv", ignoreCase = true)) {
        input.close()
        error("请选择 CSV 或词库 ZIP 文件")
    }
    return input
}

internal class EnglishDictionary(context: Context) {
    private val appContext = context.applicationContext
    private val helper = synchronized(bundledInstallLock) {
        databaseHelper ?: DictionaryDatabase(appContext).also { databaseHelper = it }
    }
    private val starter by lazy {
        appContext.assets.open("study-dictionary.csv").bufferedReader().use { readStarterDictionary(it) }
    }

    fun packs(): List<DictionaryPack> = withDatabase { database ->
        database.rawQuery("SELECT id, name, count, enabled FROM dictionary_packs ORDER BY id DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(DictionaryPack(
                    cursor.getLong(0), cursor.getString(1), cursor.getInt(2), cursor.getInt(3) != 0,
                ))
            }
        }
    }

    fun setEnabled(id: Long, enabled: Boolean) = withDatabase { database ->
        database.execSQL("UPDATE dictionary_packs SET enabled = ? WHERE id = ?", arrayOf(if (enabled) 1 else 0, id))
    }

    fun deletePack(id: Long) = withDatabase { database ->
        database.delete("dictionary_packs", "id = ?", arrayOf(id.toString()))
    }

    fun lookup(term: String): EnglishDictionaryMatch? = withDatabase { database ->
        val bundled = openBundled()
        bundled.use {
            findDictionaryMatch(term, indexedLemmas = { form ->
                fun lemmas(db: SQLiteDatabase, sql: String): List<String> =
                    db.rawQuery(sql, arrayOf(form)).use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                    }
                lemmas(database, """
                    SELECT f.lemma FROM dictionary_forms f JOIN dictionary_packs p ON p.id = f.pack_id
                    WHERE f.form = ? AND p.enabled = 1 ORDER BY p.id DESC, f.lemma
                """.trimIndent()) + lemmas(bundled, "SELECT lemma FROM forms WHERE form = ? ORDER BY lemma")
            }) { candidate ->
                database.entry("""
                    SELECT e.word, e.phonetic, e.definition, e.translation, e.pos,
                        e.collins, e.oxford, e.tags, e.bnc, e.frq
                    FROM dictionary_entries e JOIN dictionary_packs p ON p.id = e.pack_id
                    WHERE e.word = ? AND p.enabled = 1 ORDER BY p.id DESC LIMIT 1
                """.trimIndent(), candidate) ?: bundled.entry(
                    "SELECT word, phonetic, definition, translation, pos, collins, oxford, tags, bnc, frq FROM entries WHERE word = ?", candidate,
                ) ?: starter[candidate]
            }
        }
    }

    suspend fun importCsv(
        input: InputStream,
        name: String,
        onProgress: (Int) -> Unit,
    ): Int {
        val job = currentCoroutineContext()
        return input.bufferedReader(Charsets.UTF_8).use { reader ->
            val csv = DictionaryCsvReader(reader)
            val columns = DictionaryCsvColumns.fromHeader(csv.readRow() ?: error("CSV 文件为空"))
            withDatabase { database ->
                database.beginTransaction()
                try {
                    val packId = database.compileStatement("INSERT INTO dictionary_packs(name) VALUES (?)").use {
                        it.bindString(1, name)
                        it.executeInsert()
                    }
                    var imported = 0
                    database.compileStatement("""
                        INSERT OR IGNORE INTO dictionary_entries(
                            pack_id, word, phonetic, definition, translation, pos,
                            collins, oxford, tags, bnc, frq
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()).use { entryStatement ->
                        database.compileStatement("""
                            INSERT OR IGNORE INTO dictionary_forms(pack_id, form, lemma) VALUES (?, ?, ?)
                        """.trimIndent()).use { formStatement ->
                            while (true) {
                                job.ensureActive()
                                val row = csv.readRow() ?: break
                                val entry = columns.decode(row) ?: continue
                                entryStatement.bindLong(1, packId)
                                listOf(entry.word, entry.phonetic, entry.definition, entry.translation, entry.partOfSpeech)
                                    .forEachIndexed { index, value -> entryStatement.bindString(index + 2, value) }
                                entryStatement.bindLong(7, entry.collinsStars.toLong())
                                entryStatement.bindLong(8, if (entry.oxford3000) 1 else 0)
                                entryStatement.bindString(9, entry.tags)
                                entryStatement.bindLong(10, entry.bncRank.toLong())
                                entryStatement.bindLong(11, entry.frequencyRank.toLong())
                                if (entryStatement.executeInsert() == -1L) continue
                                for ((form, lemma) in dictionaryFormPairs(entry.word, row.getOrNull(columns.exchange).orEmpty())) {
                                    formStatement.bindLong(1, packId)
                                    formStatement.bindString(2, form)
                                    formStatement.bindString(3, lemma)
                                    formStatement.executeInsert()
                                }
                                imported++
                                if (imported % 2000 == 0) onProgress(imported)
                            }
                        }
                    }
                    require(imported > 0) { "CSV 中没有可导入的词条" }
                    database.execSQL("UPDATE dictionary_packs SET count = ? WHERE id = ?", arrayOf(imported.toLong(), packId))
                    job.ensureActive()
                    database.setTransactionSuccessful()
                    imported
                } finally {
                    database.endTransaction()
                }
            }
        }
    }

    private fun openBundled(): SQLiteDatabase {
        val path = synchronized(bundledInstallLock) {
            val file = java.io.File(appContext.noBackupFilesDir, BUNDLED_ASSET)
            if (!file.exists()) {
                val atomic = android.util.AtomicFile(file)
                val output = atomic.startWrite()
                try {
                    appContext.assets.open(BUNDLED_ASSET).use { it.copyTo(output) }
                    atomic.finishWrite(output)
                } catch (failure: Exception) {
                    atomic.failWrite(output)
                    throw failure
                }
            }
            java.io.File(appContext.noBackupFilesDir, "study-dictionary-ecdict-v1.db").delete()
            file
        }
        return SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY)
    }

    private fun <T> withDatabase(action: (SQLiteDatabase) -> T): T =
        action(helper.writableDatabase)

    private class DictionaryDatabase(context: Context) :
        android.database.sqlite.SQLiteOpenHelper(context, "english_dictionary.db", null, 2) {

        override fun onConfigure(db: SQLiteDatabase) {
            db.setForeignKeyConstraintsEnabled(true)
        }

        // The previous implementation left user_version at zero. SQLiteOpenHelper runs
        // onCreate in a transaction for both an empty database and that legacy database.
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE dictionary_packs(
                    id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT,
                    count INTEGER NOT NULL DEFAULT 0, enabled INTEGER NOT NULL DEFAULT 1
                )
            """.trimIndent())
            db.execSQL("""
                CREATE TABLE dictionary_entries(
                    pack_id INTEGER NOT NULL REFERENCES dictionary_packs(id) ON DELETE CASCADE,
                    word TEXT NOT NULL, phonetic TEXT NOT NULL, definition TEXT NOT NULL,
                    translation TEXT NOT NULL, pos TEXT NOT NULL,
                    collins INTEGER NOT NULL DEFAULT 0, oxford INTEGER NOT NULL DEFAULT 0,
                    tags TEXT NOT NULL DEFAULT '', bnc INTEGER NOT NULL DEFAULT 0, frq INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY(pack_id, word)
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX dictionary_entries_word ON dictionary_entries(word, pack_id)")
            db.execSQL("""
                CREATE TABLE dictionary_forms(
                    pack_id INTEGER NOT NULL REFERENCES dictionary_packs(id) ON DELETE CASCADE,
                    form TEXT NOT NULL, lemma TEXT NOT NULL, PRIMARY KEY(pack_id, form, lemma)
                ) WITHOUT ROWID
            """.trimIndent())
            db.execSQL("CREATE INDEX dictionary_forms_form ON dictionary_forms(form, pack_id)")
            val legacy = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'entries'", null)
                .use { it.moveToFirst() }
            if (legacy) {
                db.execSQL("INSERT INTO dictionary_packs(id, count) SELECT 1, COUNT(*) FROM entries HAVING COUNT(*) > 0")
                db.execSQL("""
                    INSERT INTO dictionary_entries(pack_id, word, phonetic, definition, translation, pos)
                    SELECT 1, word, phonetic, definition, translation, pos FROM entries
                """.trimIndent())
                db.execSQL("DROP TABLE entries")
            }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE dictionary_entries ADD COLUMN collins INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dictionary_entries ADD COLUMN oxford INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dictionary_entries ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE dictionary_entries ADD COLUMN bnc INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dictionary_entries ADD COLUMN frq INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    companion object {
        const val BUNDLED_COUNT = 25_000
        private const val BUNDLED_ASSET = "study-dictionary-ecdict-v2.db"
        private val bundledInstallLock = Any()
        private var databaseHelper: DictionaryDatabase? = null
    }
}

private fun SQLiteDatabase.entry(sql: String, candidate: String): EnglishDictionaryEntry? =
    rawQuery(sql, arrayOf(candidate)).use { cursor ->
        if (!cursor.moveToFirst()) null else EnglishDictionaryEntry(
            cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3), cursor.getString(4),
            cursor.getInt(5), cursor.getInt(6) != 0, cursor.getString(7), cursor.getInt(8), cursor.getInt(9),
        )
    }

internal fun dictionaryFormPairs(word: String, exchange: String): List<Pair<String, String>> =
    exchange.take(4096).split('/').mapNotNull { item ->
        val form = dictionaryStudyTerm(item.substringAfter(':', "")) ?: return@mapNotNull null
        if (form == word) return@mapNotNull null
        when (item.substringBefore(':')) {
            "0" -> word to form
            "p", "d", "i", "3", "s", "r", "t" -> form to word
            else -> null
        }
    }

internal fun findDictionaryMatch(
    term: String,
    indexedLemmas: (String) -> List<String> = { emptyList() },
    lookup: (String) -> EnglishDictionaryEntry?,
): EnglishDictionaryMatch? {
    val candidates = dictionaryLookupCandidates(term)
    val word = candidates.firstOrNull() ?: return null
    val exact = lookup(word)
    val indexed = indexedLemmas(word)
    val base = (listOfNotNull(irregularLemmas[word]) + indexed).distinct().firstNotNullOfOrNull(lookup)
    if (exact != null) return EnglishDictionaryMatch(exact, base?.word)
    return (base ?: candidates.drop(1).firstNotNullOfOrNull(lookup))?.let { EnglishDictionaryMatch(it) }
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
    val exchange: Int,
    val collins: Int,
    val oxford: Int,
    val tags: Int,
    val bnc: Int,
    val frequency: Int,
) {
    fun decode(row: List<String>): EnglishDictionaryEntry? {
        fun value(index: Int, limit: Int): String =
            row.getOrNull(index).orEmpty().trim().take(limit)

        val wordValue = normalizeDictionaryTerm(value(word, 256))
        val definitionValue = value(definition, 16_000).replace("\\n", "\n")
        val translationValue = value(translation, 16_000).replace("\\n", "\n")
        if (wordValue.isBlank() || (definitionValue.isBlank() && translationValue.isBlank())) return null
        fun rank(index: Int): Int = value(index, 16).toIntOrNull()?.coerceAtLeast(0) ?: 0
        return EnglishDictionaryEntry(
            word = wordValue,
            phonetic = value(phonetic, 256),
            definition = definitionValue,
            translation = translationValue,
            partOfSpeech = value(partOfSpeech, 256),
            collinsStars = rank(collins).coerceAtMost(5),
            oxford3000 = value(oxford, 16).let { it == "1" || it.equals("true", ignoreCase = true) },
            tags = value(tags, 512),
            bncRank = rank(bnc),
            frequencyRank = rank(frequency),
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
                exchange = indexes["exchange"] ?: -1,
                collins = indexes["collins"] ?: -1,
                oxford = indexes["oxford"] ?: -1,
                tags = indexes["tag"] ?: -1,
                bnc = indexes["bnc"] ?: -1,
                frequency = indexes["frq"] ?: -1,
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
