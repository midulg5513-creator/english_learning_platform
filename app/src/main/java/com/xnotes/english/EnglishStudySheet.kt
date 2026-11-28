package com.xnotes.english

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnglishStudySheet(
    passageText: String,
    onDismiss: () -> Unit,
    onSaveAnswer: (String, String) -> Unit,
    passage: EnglishPassage = EnglishPassage(passageText),
    session: String = "general",
    inline: Boolean = false,
    generalNotes: Boolean = false,
) {
    val context = LocalContext.current
    val preferences = remember(context) { EnglishAiPreferences(context) }
    val assistant = remember { EnglishStudyAi() }
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(preferences.read()) }
    val library = remember(context) { EnglishLibrary(context) }
    var turns by remember(session) { mutableStateOf(library.turns(session)) }
    var question by remember(session) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var settingsOpen by remember { mutableStateOf(false) }

    fun ask(kind: String, text: String = "") {
        if (busy) return
        if (passageText.length > EnglishPassageLimit) {
            message = "选文超过 ${EnglishPassageLimit} 个字符，请缩短选区后再查询。"
            return
        }
        val prompt = EnglishQuestion(kind, text.trim())
        val previous = turns
        busy = true
        message = ""
        scope.launch {
            try {
                val answer = assistant.answer(
                    settings,
                    passage,
                    prompt,
                    previous,
                    generalNotes,
                )
                turns = (previous + EnglishAiTurn(prompt, answer)).takeLast(6)
                library.saveTurns(session, turns)
                if (kind == "自由提问" && question.trim() == prompt.text) question = ""
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "AI 请求失败"
            } finally {
                busy = false
            }
        }
    }

    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 760.dp).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (generalNotes) "笔记助手" else "英语学习", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (passageText.isBlank()) "直接提问，或在阅读中选择文字后查询。"
                        else if (generalNotes) "围绕当前选文提问。" else "基于当前选文学习，也可以继续自由提问。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(enabled = turns.isNotEmpty() && !busy, onClick = {
                    turns = emptyList()
                    library.saveTurns(session, turns)
                }) { Text("清空") }
                if (inline) TextButton(onClick = onDismiss) { Text("关闭") }
                IconButton(onClick = { settingsOpen = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "AI 设置")
                }
            }
            if (passageText.isNotBlank()) Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                SelectionContainer {
                    Text(
                        passageText,
                        Modifier.fillMaxWidth().padding(14.dp),
                        maxLines = 5,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (passageText.isNotBlank()) Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { ask(if (generalNotes) "总结笔记选文" else "自动讲解") }, enabled = !busy) {
                    Text(if (generalNotes) "总结选文" else "AI 讲解")
                }
            }
            HorizontalDivider()
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 390.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (turns.isEmpty() && !busy) item {
                    Text("暂无对话",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                itemsIndexed(turns) { _, turn ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(turn.question.label, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { onSaveAnswer(passageText, "## ${turn.question.label}\n\n${turn.answer.plainText}") }) {
                            Text("保存到笔记")
                        }
                        EnglishAnswer(turn.answer)
                        HorizontalDivider()
                    }
                }
                if (busy) item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在查询…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = question,
                onValueChange = { if (it.length <= AI_QUESTION_LIMIT) question = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("直接问 AI") },
                placeholder = { Text(if (generalNotes) "例如：这段笔记有哪些待办事项？" else "例如：这里的 turn out 为什么这样用？") },
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (question.isNotBlank()) ask("自由提问", question)
                }),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = { ask("自由提问", question) },
                    enabled = question.isNotBlank() && !busy) { Text("发送") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    if (inline) content() else ModalBottomSheet(onDismissRequest = onDismiss) { content() }

    if (settingsOpen) EnglishAiSettingsDialog(
        initial = settings,
        preferences = preferences,
        assistant = assistant,
        close = { settingsOpen = false },
        onSaved = { settings = it; settingsOpen = false },
    )
}

private const val EnglishPassageLimit = 16_000

@Composable
private fun EnglishAnswer(answer: EnglishAiAnswer) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (answer.sections.isEmpty()) Text(answer.fallback, style = MaterialTheme.typography.bodyMedium)
            answer.sections.forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(section.title, color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                    section.lines.forEach { line ->
                        Text(if (section.lines.size > 1) "• $line" else line,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun EnglishAiSettingsDialog(
    initial: EnglishAiSettings,
    preferences: EnglishAiPreferences,
    assistant: EnglishStudyAi,
    close: () -> Unit,
    onSaved: (EnglishAiSettings) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var url by remember(initial) { mutableStateOf(initial.url) }
    var model by remember(initial) { mutableStateOf(initial.model) }
    var key by remember(initial) { mutableStateOf(initial.key) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val settings = EnglishAiSettings(url.trim(), model.trim(), key.trim())

    AlertDialog(
        onDismissRequest = close,
        title = { Text("AI 设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("使用 OpenAI 兼容的 HTTPS Chat Completions 接口。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(url, { url = it }, label = { Text("API 地址") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(model, { model = it }, label = { Text("模型名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(key, { key = it }, label = { Text("API 密钥") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            assistant.test(settings)
                            message = "连接成功"
                        } catch (error: Exception) {
                            message = error.message ?: "连接失败"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "正在测试…" else "测试连接") }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && url.isNotBlank() && model.isNotBlank(), onClick = {
                runCatching { preferences.save(settings) }
                    .onSuccess { onSaved(settings) }
                    .onFailure { message = it.message ?: "无法保存设置" }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}
