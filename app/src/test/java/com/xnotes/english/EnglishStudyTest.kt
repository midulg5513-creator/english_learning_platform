package com.xnotes.english

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishStudyTest {
    @Test fun longSectionsKeepStableOffsetsAndBoundedParts() {
        val first = ("A paragraph with ordinary words.\n\n").repeat(1700)
        val book = EnglishDocument("Book", listOf(EnglishSection("First", first), EnglishSection("Next", "Last.")))
        assertEquals("Next", book.text.substring(book.chapterOffsets[1]).substringBefore('\n'))
        assertTrue(book.partOffsets.size > 2)
        assertTrue((book.partOffsets + book.text.length).zipWithNext().all { (start, end) -> end - start <= 24_002 })
    }

    @Test fun softWrapsDoNotDeleteRealHyphens() {
        assertEquals("continued\nwell-\nknown", joinPdfLines("con\u00ad\ntinued\nwell-\nknown"))
    }

    @Test fun responseUsesKnownSectionsAndHandlesPlainText() {
        val ai = EnglishStudyAi()
        val result = ai.parseEnglishAnswer("""{"explanation":"Meaning","examples":["Example",42],"other":"Ignore"}""")
        assertEquals(listOf(listOf("Meaning"), listOf("Example")), result.sections.map { it.lines })
        assertEquals("Plain reply", ai.parseEnglishAnswer("Plain reply").fallback)
    }
}
