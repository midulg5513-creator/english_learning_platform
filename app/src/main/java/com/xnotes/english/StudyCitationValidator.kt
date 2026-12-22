package com.xnotes.english

internal object StudyCitationValidator {
    private val citation = Regex("\\[([1-9][0-9]*)]")

    fun validIds(answer: String, excerpts: List<StudyExcerpt>): Set<Int> = citation.findAll(answer)
        .mapNotNull { it.groupValues[1].toIntOrNull() }
        .filter { it in 1..excerpts.size }
        .toSet()

    fun isValid(id: Int, excerpts: List<StudyExcerpt>): Boolean = id in 1..excerpts.size
}
