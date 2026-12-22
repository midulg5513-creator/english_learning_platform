package com.xnotes.english

import org.json.JSONArray
import org.json.JSONObject

internal data class StudyResponse(
    val intent: String = "general_question",
    val answer: String = "",
    val translation: String = "",
    val keyPoints: List<String> = emptyList(),
    val vocabulary: List<String> = emptyList(),
    val grammar: List<String> = emptyList(),
    val examples: List<String> = emptyList(),
    val sources: List<StudyResponseSource> = emptyList(),
    val nextActions: List<String> = emptyList(),
    val confidence: String = "medium",
    val fallback: String = "",
)

internal data class StudyResponseSource(
    val id: String,
    val location: String = "",
    val quote: String = "",
)

internal object StudyResponseParser {
    fun parse(raw: String): StudyResponse {
        val text = raw.trim()
        val jsonText = text.removePrefix("```").let { value ->
            if (value.startsWith("json", ignoreCase = true)) value.drop(4).trimStart() else value
        }.removeSuffix("```").trim()
        val value = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: return StudyResponse(fallback = text)
        fun strings(key: String): List<String> = when (val item = value.opt(key)) {
            is String -> listOf(item.trim()).filter(String::isNotBlank)
            is JSONArray -> (0 until item.length()).mapNotNull { item.optString(it).trim().takeIf(String::isNotBlank) }
            else -> emptyList()
        }
        val sources = value.optJSONArray("sources")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val source = array.optJSONObject(index) ?: return@mapNotNull null
                val id = source.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                StudyResponseSource(id, source.optString("location"), source.optString("quote").ifBlank { source.optString("text") })
            }
        }.orEmpty()
        return StudyResponse(
            intent = value.optString("intent", "general_question"),
            answer = value.optString("answer").ifBlank { value.optString("explanation") },
            translation = value.optString("translation"),
            keyPoints = strings("key_points").ifEmpty { strings("notes") },
            vocabulary = strings("vocabulary"), grammar = strings("grammar"), examples = strings("examples"),
            sources = sources, nextActions = strings("next_actions"),
            confidence = value.optString("confidence", "medium"), fallback = text,
        )
    }
}
