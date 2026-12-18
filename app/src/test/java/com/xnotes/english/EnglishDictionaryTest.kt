package com.xnotes.english

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishDictionaryTest {
    @Test fun lookupRecognizesWordsAndShortPhrases() {
        assertEquals("turn out", dictionaryStudyTerm("“Turn out.”"))
        assertEquals("don't", dictionaryStudyTerm("Don’t"))
        assertNull(dictionaryStudyTerm("One sentence. Another sentence."))
        assertNull(dictionaryStudyTerm("Two\nparagraphs"))
        assertEquals(listOf("went", "go"), dictionaryLookupCandidates("WENT"))
        assertTrue(dictionaryLookupCandidates("running").contains("run"))
        assertTrue(dictionaryLookupCandidates("studies").contains("study"))
        assertEquals(listOf("turn out"), dictionaryLookupCandidates("turn out"))
    }

    @Test fun decodesQuotedCsvAndMultilineDefinitions() {
        val input = "\uFEFF\"word\",translation,definition,phonetic,pos\r\n" +
            "look up,\"查询, 查阅\\n仰望\",\"Find \"\"information\"\".\r\nLook above.\",,v."
        val reader = DictionaryCsvReader(input.reader())
        val columns = DictionaryCsvColumns.fromHeader(checkNotNull(reader.readRow()))
        val entry = columns.decode(checkNotNull(reader.readRow()))
        assertEquals("look up", entry?.word)
        assertEquals("查询, 查阅\n仰望", entry?.translation)
        assertEquals("Find \"information\".\r\nLook above.", entry?.definition)
        assertEquals("v.", entry?.partOfSpeech)
        assertNull(reader.readRow())
    }

    @Test fun exactInflectionOffersBaseFormWithoutReplacingItsDefinition() {
        val went = EnglishDictionaryEntry("went", "", "", "go 的过去式", "")
        val go = EnglishDictionaryEntry("go", "", "", "去", "")
        val entries = mapOf("went" to went, "go" to go)
        assertEquals(EnglishDictionaryMatch(went, "go"), findDictionaryMatch("WENT", lookup = entries::get))
        assertEquals(EnglishDictionaryMatch(go), findDictionaryMatch("went", lookup = mapOf("go" to go)::get))
        assertEquals(EnglishDictionaryMatch(went), findDictionaryMatch("went", lookup = mapOf("went" to went)::get))
        assertNull(findDictionaryMatch("went") { null })
    }

    @Test fun indexedInflectionSupportsForwardAndReverseExchange() {
        assertEquals(listOf("swam" to "swim", "swum" to "swim"),
            dictionaryFormPairs("swim", "p:swam/d:swum"))
        assertEquals(listOf("swam" to "swim"), dictionaryFormPairs("swam", "0:swim/1:p"))
        val swim = EnglishDictionaryEntry("swim", "", "", "游泳", "")
        assertEquals(EnglishDictionaryMatch(swim),
            findDictionaryMatch("swum", { listOf("swim") }) { if (it == "swim") swim else null })
    }

    @Test fun exactEntryWinsOverIndexedAndHeuristicForms() {
        val studies = EnglishDictionaryEntry("studies", "", "", "研究", "")
        val study = EnglishDictionaryEntry("study", "", "", "学习", "")
        val entries = mapOf("studies" to studies, "study" to study)
        assertEquals(EnglishDictionaryMatch(studies, "study"),
            findDictionaryMatch("studies", { listOf("study", "study", "missing") }, entries::get))
        assertEquals(EnglishDictionaryMatch(study),
            findDictionaryMatch("studies", lookup = mapOf("study" to study)::get))
        assertNull(findDictionaryMatch("  ", lookup = entries::get))
    }

    @Test fun malformedOrUnsupportedFormsAreIgnored() {
        assertEquals(listOf("went" to "go", "goes" to "go"), dictionaryFormPairs("go",
            "p:went/d:go/x:unknown/i:two\nlines/s:123/3:goes!/broken"))
        assertEquals(emptyList<Pair<String, String>>(), dictionaryFormPairs("go", ""))
        assertEquals(listOf("turns out"), dictionaryLookupCandidates("turns out"))
    }

    @Test fun decodesBomHeaderAndSkipsEmptyDefinitions() {
        val csv = DictionaryCsvReader("\uFEFFword,translation,exchange\nSwim,游泳,p:swam/d:swum\nblank,,\n".reader())
        val columns = DictionaryCsvColumns.fromHeader(checkNotNull(csv.readRow()))
        val row = checkNotNull(csv.readRow())
        assertEquals("swim", columns.decode(row)?.word)
        assertEquals(2, columns.exchange)
        assertNull(columns.decode(checkNotNull(csv.readRow())))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCsvWithoutDefinitions() {
        DictionaryCsvColumns.fromHeader(listOf("word", "phonetic"))
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsTrailingTextAfterQuotedField() {
        DictionaryCsvReader("word,\"quoted\"unexpected".reader()).readRow()
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsUnclosedQuotes() {
        DictionaryCsvReader("word,\"unterminated".reader()).readRow()
    }
}
