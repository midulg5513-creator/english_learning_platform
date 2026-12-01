package com.xnotes.english

import java.text.BreakIterator
import java.util.Locale

internal fun relocateStudyQuote(text: String, quote: String, originalStart: Int): Int? {
    if (quote.isBlank()) return null
    if (originalStart >= 0 && text.startsWith(quote, originalStart)) return originalStart
    val first = text.indexOf(quote)
    return first.takeIf { it >= 0 && text.indexOf(quote, it + 1) < 0 }
}

internal fun vocabularyExample(passage: EnglishPassage): String {
    val word = passage.selection
    if (word.isBlank() || (passage.before.isBlank() && passage.after.isBlank())) return ""
    fun normalize(text: String) = if (passage.hasPdfLineWraps) joinStudyLineWraps(text) else text
    val before = normalize(passage.before)
    val selection = normalize(word)
    val after = normalize(passage.after)
    val text = before + selection + after
    val start = before.length
    val sentence = expandStudyText(text, start, start + selection.length, paragraph = false)
    if (sentence.isEmpty() || sentence.count() > 500) return ""
    return text.substring(sentence).replace(Regex("\\s+"), " ").trim()
}

private fun joinStudyLineWraps(text: String): String = text
    .replace("\r\n", "\n")
    .replace('\r', '\n')
    .replace(Regex("(?<=[A-Za-z])\\u00ad\\n(?=[a-z])"), "")
    .replace(Regex("(?<=[A-Za-z]-)\\n(?=[a-z])"), "")
    .replace(Regex("\\n[ \\t]*\\n"), "\n\n")
    .replace(Regex("(?<!\\n)\\n(?!\\n)"), " ")

internal fun expandStudyText(text: String, start: Int, end: Int, paragraph: Boolean): IntRange {
    if (start !in 0 until end || end > text.length) return IntRange.EMPTY
    val from: Int
    val to: Int
    if (paragraph) {
        val breaks = Regex("(?:\\r\\n|\\n|\\r)[ \\t]*(?:\\r\\n|(?<!\\r)\\n|\\r(?!\\n))").findAll(text).toList()
        from = breaks.lastOrNull { it.range.last < start }?.range?.last?.plus(1) ?: 0
        to = breaks.firstOrNull { it.range.first >= end }?.range?.first ?: text.length
    } else {
        val bounds = BreakIterator.getSentenceInstance(Locale.ENGLISH).apply { setText(text) }
        from = bounds.preceding(start + 1).coerceAtLeast(0)
        to = bounds.following(end - 1).takeIf { it != BreakIterator.DONE } ?: text.length
    }
    var first = from
    var last = to
    while (first < start && text[first].isWhitespace()) first++
    while (last > end && text[last - 1].isWhitespace()) last--
    return first until last
}
