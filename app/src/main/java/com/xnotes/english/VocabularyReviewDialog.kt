package com.xnotes.english

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun VocabularyReviewDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memory = remember(context) { StudyMemoryStore(context) }
    var card by remember { mutableStateOf<VocabularyCard?>(null) }
    var busy by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    suspend fun load(previous: VocabularyCard? = null, remembered: Boolean = false) {
        busy = true
        failure = false
        try {
            val savedNote = note
            card = withContext(Dispatchers.IO) {
                StudyVocabulary(context).use {
                    if (previous != null) it.review(previous, remembered, savedNote)
                    it.next()
                }
            }
            if (previous != null) previous.source?.let { source ->
                val materialId = EnglishLibrary(context).material(source.uri)
                val sessionId = memory.upsertSession(materialId, previous.word, StudyTask.REVIEW_EXERCISE.name)
                memory.addRecord(sessionId, materialId, "review", JSONObject()
                    .put("word", previous.word).put("remembered", remembered).put("note", savedNote).toString())
            }
            revealed = false
            note = card?.note.orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = true
        } finally {
            busy = false
        }
    }

    LaunchedEffect(Unit) { load() }
    val current = card
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("复习词汇") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    busy -> Text("正在读取…")
                    failure -> Text("无法读取或保存复习记录")
                    current == null -> Text("暂无到期词汇")
                    else -> {
                        Text(current.word)
                        if (revealed) {
                            Text(current.definition)
                            val excerpt = current.example.ifBlank { current.quote }
                            if (excerpt.isNotBlank()) Text(excerpt)
                            OutlinedTextField(note, { note = it.take(1000) }, label = { Text("个人备注") })
                            current.source?.let { source ->
                                TextButton(onClick = {
                                    openStudyDocument(context, source.uri, source.range, source.quote.takeIf(String::isNotBlank))
                                    onDismiss()
                                }) { Text("查看原文") }
                            }
                            TextButton(onClick = { scope.launch { load(current) } }) { Text("没记住") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                failure -> TextButton(onClick = { scope.launch { load() } }) { Text("重新读取") }
                current != null && !busy -> TextButton(onClick = {
                    if (revealed) scope.launch { load(current, remembered = true) } else revealed = true
                }) { Text(if (revealed) "记住了" else "显示释义") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
