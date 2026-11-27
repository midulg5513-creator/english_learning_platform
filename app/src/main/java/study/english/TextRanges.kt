package study.english

import java.text.BreakIterator
import java.util.Locale

data class Sentence(val start: Int, val end: Int, val text: String)

fun sentences(text: String): List<Sentence> {
    val boundaries = BreakIterator.getSentenceInstance(Locale.ENGLISH).apply { setText(text) }
    val result = mutableListOf<Sentence>()
    var start = boundaries.first()
    for (end in generateSequence { boundaries.next().takeUnless { it == BreakIterator.DONE } }) {
        val raw = text.substring(start, end)
        if (end < text.length && abbreviation.containsMatchIn(raw.trimEnd())) continue
        if (raw.isNotBlank()) {
            val first = start + raw.indexOfFirst { !it.isWhitespace() }
            val last = start + raw.indexOfLast { !it.isWhitespace() } + 1
            result += Sentence(first, last, text.substring(first, last))
        }
        start = end
    }
    return result
}

private val abbreviation = Regex("""(?i)\b(?:mr|mrs|ms|dr|prof|sr|jr|st|vs|e\.g|i\.e)\.$""")

fun wordAt(text: String, offset: Int): IntRange? {
    if (offset !in text.indices) return null
    fun word(c: Char) = c.isLetterOrDigit() || c in "'’-"
    if (!word(text[offset])) return null
    var start = offset
    var end = offset + 1
    while (start > 0 && word(text[start - 1])) start--
    while (end < text.length && word(text[end])) end++
    return start until end
}

internal fun displayPoint(x: Float, y: Float, width: Float, height: Float, rotation: Int): Pair<Float, Float> =
    when (rotation) {
        90 -> y / height to x / width
        180 -> (1 - x / width) to y / height
        270 -> (1 - y / height) to (1 - x / width)
        else -> x / width to (1 - y / height)
    }
