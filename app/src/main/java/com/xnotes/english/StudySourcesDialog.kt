package com.xnotes.english

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun StudySourcesDialog(
    settings: EnglishAiSettings,
    assistant: EnglishStudyAi,
    search: suspend (String) -> List<StudyExcerpt>,
    onDismiss: () -> Unit,
    onOpen: (StudyExcerpt) -> Unit,
    librarySearch: Boolean = false,
    answerScope: String,
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val library = remember(context) { EnglishLibrary(context) }
    val memory = remember(context) { StudyMemoryStore(context) }
    val saved = remember(answerScope) { library.sourceAnswer(answerScope) }
    var question by remember(answerScope) { mutableStateOf(saved?.question.orEmpty()) }
    var keywords by remember(answerScope) { mutableStateOf(saved?.keywords.orEmpty()) }
    var searched by remember(answerScope) { mutableStateOf("") }
    var excerpts by remember(answerScope) { mutableStateOf(emptyList<StudyExcerpt>()) }
    var answer by remember(answerScope) { mutableStateOf("") }
    var lastAnswer by remember(answerScope) { mutableStateOf(saved) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun runRequest(action: suspend () -> Unit) {
        busy = true
        error = ""
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "请求失败"
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (librarySearch) "问资料库" else "问本篇") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(question, {
                    question = it.take(AI_QUESTION_LIMIT)
                    excerpts = emptyList()
                    answer = ""
                    searched = ""
                    error = ""
                }, Modifier.fillMaxWidth(), enabled = !busy, maxLines = 4,
                    label = { Text("问题") })
                OutlinedTextField(keywords, {
                    keywords = it.take(AI_QUESTION_LIMIT)
                    excerpts = emptyList()
                    answer = ""
                    searched = ""
                    error = ""
                }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                    label = { Text("原文关键词（可选）") })
                TextButton(enabled = !busy && question.isNotBlank(), onClick = {
                    keyboard?.hide()
                    runRequest {
                        answer = ""
                        searched = ""
                        excerpts = emptyList()
                        excerpts = search(keywords.trim().ifBlank { question.trim() })
                        searched = question.trim()
                    }
                }) { Text(if (librarySearch) "在资料库检索" else "在本篇检索") }
                if (busy) Text("处理中…")
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (searched.isNotEmpty() && excerpts.isEmpty()) Text("未找到匹配片段，请尝试原文关键词。")
                lastAnswer?.let { result ->
                    if (answer.isBlank()) {
                        Text("上次回答", style = MaterialTheme.typography.titleSmall)
                        Text(result.question)
                        SourceAnswerText(result.answer, result.excerpts, onOpen)
                    }
                    TextButton(enabled = !busy, onClick = {
                        library.saveSourceAnswer(answerScope, null)
                        lastAnswer = null
                        answer = ""
                    }) { Text("清除上次回答") }
                }
                if (answer.isNotBlank()) {
                    SourceAnswerText(answer, excerpts, onOpen)
                }
                excerpts.forEachIndexed { index, excerpt ->
                    TextButton(onClick = { onOpen(excerpt) }) { Text("[${index + 1}] ${excerpt.label}") }
                    Text(excerpt.text, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && excerpts.isNotEmpty(), onClick = {
                runRequest {
                    answer = assistant.answerWithSources(settings, searched, excerpts).plainText
                    val result = SourceAnswer(searched, keywords.trim(), excerpts, answer)
                    library.saveSourceAnswer(answerScope, result)
                    val memorySession = memory.upsertSession(answerScope, answerScope, StudyTask.DOCUMENT_QUESTION.name)
                    memory.saveSourceAnswer(memorySession, answerScope, excerpts, answer)
                    lastAnswer = result
                }
            }) { Text("将片段发给 AI") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun SourceAnswerText(answer: String, excerpts: List<StudyExcerpt>, onOpen: (StudyExcerpt) -> Unit) {
    val linkStyle = TextLinkStyles(style = SpanStyle(
        color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline,
    ))
    Text(buildAnnotatedString {
        var start = 0
        for (match in sourceCitation.findAll(answer)) {
            val id = match.groupValues[1].toIntOrNull() ?: continue
            val excerpt = excerpts.getOrNull(id - 1)
            if (excerpt == null) {
                append(match.value)
                continue
            }
            append(answer.substring(start, match.range.first))
            withLink(LinkAnnotation.Clickable(match.value, linkStyle) { onOpen(excerpt) }) { append(match.value) }
            start = match.range.last + 1
        }
        append(answer.substring(start))
    })
}

private val sourceCitation = Regex("\\[([1-4])]")
