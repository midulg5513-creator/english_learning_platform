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

enum class SelectionExtent { Sentence, Paragraph, PreviousSentence, NextSentence }

internal fun expandRange(
    text: String,
    start: Int,
    end: Int,
    extent: SelectionExtent,
    lines: List<Sentence>,
    paragraphStarts: List<Int> = emptyList(),
): IntRange? {
    if (start !in 0 until end || end > text.length) return null
    if (extent == SelectionExtent.Paragraph) {
        val separators = if (paragraphStarts.size > 1) paragraphStarts.map { it until it }
        else paragraphBreak.findAll(text).map { it.range }.toList()
        val first = separators.lastOrNull { it.last < start }?.let { it.last + 1 } ?: 0
        val last = separators.firstOrNull { it.first >= end }?.first ?: text.length
        return trimRange(text, first, last)
    }

    val first = lines.indexOfFirst { it.end > start }
    val last = lines.indexOfLast { it.start < end }
    if (first < 0 || last < first) return null
    return when (extent) {
        SelectionExtent.Sentence -> minOf(start, lines[first].start) until maxOf(end, lines[last].end)
        SelectionExtent.PreviousSentence -> (lines.getOrNull(first - 1)?.start ?: start) until end
        SelectionExtent.NextSentence -> start until (lines.getOrNull(last + 1)?.end ?: end)
        SelectionExtent.Paragraph -> error("Paragraph handled above")
    }
}

private val paragraphBreak = Regex("""\n[ \t]*\n(?:[ \t]*\n)*""")

internal fun trimRange(text: String, start: Int, end: Int): IntRange? {
    if (start !in 0 until end || end > text.length) return null
    var first = start
    var last = end
    while (first < last && text[first].isWhitespace()) first++
    while (last > first && text[last - 1].isWhitespace()) last--
    return if (first < last) first until last else null
}

internal fun displayPoint(x: Float, y: Float, width: Float, height: Float, rotation: Int): Pair<Float, Float> =
    when (rotation) {
        90 -> y / height to x / width
        180 -> (1 - x / width) to y / height
        270 -> (1 - y / height) to (1 - x / width)
        else -> x / width to (1 - y / height)
    }
