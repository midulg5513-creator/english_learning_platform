package study.english

import org.junit.Assert.*
import org.junit.Test

class TextRangesTest {
    @Test fun sentenceOffsetsMatchOriginalText() {
        val source = "  Dr. Smith arrived.\n She didn't stay.  "
        val parts = sentences(source)
        assertEquals(listOf("Dr. Smith arrived.", "She didn't stay."), parts.map { it.text })
        parts.forEach { assertEquals(it.text, source.substring(it.start, it.end)) }
    }

    @Test fun wordSelectionPreservesApostrophesAndHyphens() {
        val source = "don't re-read."
        assertEquals(0..4, wordAt(source, 3))
        assertEquals(6..12, wordAt(source, 8))
        assertNull(wordAt(source, source.lastIndex))
        assertNull(wordAt(source, source.length))
    }

    @Test fun pageCoordinatesRotateAroundTheCroppedPage() {
        listOf(0 to (.2f to .75f), 90 to (.25f to .2f), 180 to (.8f to .25f),
            270 to (.75f to .8f)).forEach { (rotation, expected) ->
            val actual = displayPoint(20f, 50f, 100f, 200f, rotation)
            assertEquals(expected.first, actual.first, .0001f)
            assertEquals(expected.second, actual.second, .0001f)
        }
    }
}
