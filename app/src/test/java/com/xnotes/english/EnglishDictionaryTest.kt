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
        assertEquals(EnglishDictionaryMatch(went, "go"), findDictionaryMatch("WENT", entries::get))
        assertEquals(EnglishDictionaryMatch(go), findDictionaryMatch("went", mapOf("go" to go)::get))
        assertEquals(EnglishDictionaryMatch(went), findDictionaryMatch("went", mapOf("went" to went)::get))
        assertNull(findDictionaryMatch("went") { null })
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsUnclosedQuotes() {
        DictionaryCsvReader("word,\"unterminated".reader()).readRow()
    }
}
