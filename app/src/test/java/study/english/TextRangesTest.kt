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

    @Test fun expandsAcrossSentencesAndKeepsOriginalOffsets() {
        val source = "Dr. Smith arrived. Then he left.\n\nShe stayed. Finally, we spoke."
        val lines = sentences(source)
        val start = source.indexOf("arrived")
        val end = source.indexOf("left") + 4
        fun expand(extent: SelectionExtent) = source.substring(requireNotNull(expandRange(source, start, end, extent, lines)))
        assertEquals("Dr. Smith arrived. Then he left.", expand(SelectionExtent.Sentence))
        assertEquals("Dr. Smith arrived. Then he left.", expand(SelectionExtent.Paragraph))
        assertEquals("arrived. Then he left.\n\nShe stayed.", expand(SelectionExtent.NextSentence))
    }

    @Test fun usesPdfParagraphStartsWithoutChangingSelectionOffsets() {
        val source = "First line.\nContinued.\nAnother paragraph."
        val next = source.indexOf("Another")
        val range = expandRange(source, 3, 6, SelectionExtent.Paragraph, emptyList(), listOf(0, next))
        assertEquals("First line.\nContinued.", source.substring(requireNotNull(range)))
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
