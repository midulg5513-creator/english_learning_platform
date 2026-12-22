package com.xnotes.english

/** Deterministic client-side routing for the study assistant. */
internal enum class StudyTask {
    WORD_LOOKUP, WORD_FORM_LOOKUP, PHRASE_EXPLANATION, SENTENCE_EXPLANATION,
    DOCUMENT_QUESTION, IMAGE_QUESTION, NOTE_ORGANIZATION, REVIEW_EXERCISE, GENERAL_QUESTION,
}

internal data class StudyRoute(val task: StudyTask, val label: String, val useModel: Boolean)

internal object StudyAgentRouter {
    private val singleWord = Regex("[\\p{L}]+(?:['’-][\\p{L}]+)?")

    fun classify(kind: String, text: String, selection: String = "", hasImage: Boolean = false,
                 hasDocumentSearch: Boolean = false, generalNotes: Boolean = false): StudyTask {
        if (hasImage) return StudyTask.IMAGE_QUESTION
        if (hasDocumentSearch && kind == "资料问答") return StudyTask.DOCUMENT_QUESTION
        if (generalNotes && kind.contains("笔记")) return StudyTask.NOTE_ORGANIZATION
        if (kind.contains("练习")) return StudyTask.REVIEW_EXERCISE
        if (kind == "自由提问" && singleWord.matches(text.trim())) return StudyTask.WORD_LOOKUP
        if (kind.contains("词")) return StudyTask.WORD_LOOKUP
        if (kind.contains("短语")) return StudyTask.PHRASE_EXPLANATION
        if (kind.contains("句") || selection.trim().matches(Regex(".*[.!?].*"))) return StudyTask.SENTENCE_EXPLANATION
        return StudyTask.GENERAL_QUESTION
    }

    fun route(task: StudyTask, localDictionaryHit: Boolean = false): StudyRoute = when {
        task == StudyTask.WORD_LOOKUP && localDictionaryHit -> StudyRoute(task, "已使用离线词典", false)
        task == StudyTask.DOCUMENT_QUESTION -> StudyRoute(task, "将检索本地资料", true)
        task == StudyTask.IMAGE_QUESTION -> StudyRoute(task, "截图题目", true)
        task == StudyTask.WORD_LOOKUP -> StudyRoute(task, "词典未命中，将请求 AI", true)
        else -> StudyRoute(task, "AI 学习助手", true)
    }.also { StudyAgentDebug.routed(it.task, localDictionaryHit, it.useModel) }
}
