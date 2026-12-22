package com.xnotes.english

import org.json.JSONObject

internal enum class StudyToolAccess { READ_ONLY, WRITE, EXTERNAL }

internal data class StudyToolDefinition(
    val name: String,
    val access: StudyToolAccess,
    val requiresConfirmation: Boolean = false,
)

internal class StudyToolRegistry private constructor(
    private val tools: Map<String, StudyToolDefinition>,
) {
    fun definition(name: String): StudyToolDefinition? = tools[name]

    fun canInvoke(name: String, arguments: JSONObject, confirmed: Boolean = false): Boolean {
        val tool = tools[name] ?: return false
        if (tool.requiresConfirmation && !confirmed) return false
        if (arguments.length() > 12) return false
        return arguments.keys().asSequence().all { key ->
            val value = arguments.opt(key)
            value !is JSONObject && value !is org.json.JSONArray &&
                (value !is String || (value.length <= 32_000 && !value.contains("file://")))
        }
    }

    companion object {
        fun default(): StudyToolRegistry = StudyToolRegistry(listOf(
            StudyToolDefinition("lookup_dictionary", StudyToolAccess.READ_ONLY),
            StudyToolDefinition("search_document", StudyToolAccess.READ_ONLY),
            StudyToolDefinition("get_nearby_context", StudyToolAccess.READ_ONLY),
            StudyToolDefinition("get_note_history", StudyToolAccess.READ_ONLY),
            StudyToolDefinition("save_note", StudyToolAccess.WRITE, true),
            StudyToolDefinition("save_vocabulary", StudyToolAccess.WRITE, true),
            StudyToolDefinition("create_review_card", StudyToolAccess.WRITE, true),
            StudyToolDefinition("generate_exercise", StudyToolAccess.EXTERNAL, true),
            StudyToolDefinition("read_aloud", StudyToolAccess.READ_ONLY),
            StudyToolDefinition("summarize_session", StudyToolAccess.EXTERNAL),
        ).associateBy(StudyToolDefinition::name))
    }
}
