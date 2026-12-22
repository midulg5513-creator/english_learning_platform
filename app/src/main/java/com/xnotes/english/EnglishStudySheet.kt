package com.xnotes.english

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import com.xnotes.R
import org.json.JSONObject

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
    imageFile: java.io.File? = null,
    onReplaceImage: (() -> Unit)? = null,
    searchDocument: (suspend (String) -> List<StudyExcerpt>)? = null,
    onOpenExcerpt: ((StudyExcerpt) -> Unit)? = null,
    vocabularySource: StudySource? = null,
    librarySearch: Boolean = false,
    sourceAnswerScope: String = session,
    contextLabel: String = "",
    contextLocation: String = "",
    onOpenListening: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val preferences = remember(context) { EnglishAiPreferences(context) }
    val assistant = remember { EnglishStudyAi() }
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(preferences.read()) }
    val library = remember(context) { EnglishLibrary(context) }
    val memory = remember(context) { StudyMemoryStore(context) }
    val toolRegistry = remember { StudyToolRegistry.default() }
    var topic by remember(session) { mutableStateOf(library.activeTopic(session)) }
    var turns by remember(session) { mutableStateOf(library.turns(topic)) }
    val conversationScroll = rememberLazyListState()
    LaunchedEffect(topic, turns) {
        conversationScroll.scrollToItem(turns.lastIndex.coerceAtLeast(0))
    }
    var question by remember(session) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var settingsOpen by remember { mutableStateOf(false) }
    var preferenceOpen by remember { mutableStateOf(false) }
    var dictionaryOpen by remember(session) { mutableStateOf(false) }
    var sourcesOpen by remember(session) { mutableStateOf(false) }
    var reviewOpen by remember(session) { mutableStateOf(false) }
    val visionPreferences = remember(context) { EnglishAiPreferences(context, vision = true) }
    var visionSettings by remember { mutableStateOf(visionPreferences.read()) }
    var visionSettingsOpen by remember { mutableStateOf(false) }
    var image by remember(imageFile) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var ocrText by remember(imageFile) { mutableStateOf("") }
    var useVision by remember(imageFile) { mutableStateOf(false) }
    var removed by remember(imageFile) { mutableStateOf(false) }
    var expanded by remember(passageText) { mutableStateOf(false) }
    val showDictionary = imageFile == null && (!generalNotes || searchDocument != null)
    var goal by remember(session) { mutableStateOf(library.goal(topic)) }
    var recognizing by remember(imageFile) { mutableStateOf(false) }
    var retry by remember(session) { mutableStateOf<Pair<String, String>?>(null) }
    var routeStatus by remember(session) { mutableStateOf("") }
    var conversationMenuOpen by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deleteMemoryConfirm by remember { mutableStateOf(false) }
    var memoryOpen by remember { mutableStateOf(false) }

    LaunchedEffect(imageFile) {
        val file = imageFile ?: return@LaunchedEffect
        recognizing = true
        try {
            val bitmap = withContext(Dispatchers.IO) { readStudyImage(file) }
            image = bitmap
            ocrText = recognizeStudyImage(bitmap)
            if (ocrText.isBlank()) message = "未识别到文字，可手动输入或切换视觉模型。"
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            message = failure.message ?: "截图识别失败"
        } finally {
            recognizing = false
        }
    }

    fun ask(kind: String, text: String = "") {
        if (busy) return
        val hasImage = imageFile != null && !removed
        val attachment = if (hasImage && useVision) image else null
        if (hasImage && (if (useVision) attachment == null else ocrText.isBlank())) {
            message = "请确认截图或输入题目文字。"
            return
        }
        val material = if (hasImage) EnglishPassage(if (useVision) "" else ocrText) else passage
        if (material.selection.length > EnglishPassageLimit) {
            message = "选文超过 ${EnglishPassageLimit} 个字符，请缩短选区后再查询。"
            return
        }
        val prompt = EnglishQuestion(if (hasImage && kind == "自由提问") "题目追问" else kind, text.trim())
        val task = StudyAgentRouter.classify(prompt.kind, prompt.text, material.selection, hasImage,
            hasDocumentSearch = searchDocument != null, generalNotes = generalNotes)
        val previous = turns
        busy = true
        message = ""
        retry = null
        scope.launch {
            try {
                val dictionaryMatch = if (task == StudyTask.WORD_LOOKUP) withContext(Dispatchers.IO) {
                    val args = JSONObject().put("term", prompt.text.trim())
                    if (!toolRegistry.canInvoke("lookup_dictionary", args)) null
                    else EnglishDictionary(context).lookup(prompt.text.trim())
                } else null
                val route = StudyAgentRouter.route(task, dictionaryMatch != null)
                routeStatus = route.label
                if (route.useModel) StudyAgentDebug.modelCall(task)
                val summary = previous.takeLast(4).joinToString("\n") { turn ->
                    "${turn.question.label}: ${turn.answer.plainText.take(500)}"
                }.take(4000)
                val memorySession = memory.upsertSession(sourceAnswerScope, topic, task.name, goal, summary)
                if (dictionaryMatch != null && !generalNotes && !hasImage) {
                    val entry = dictionaryMatch.entry
                    val answer = EnglishAiAnswer(listOf(EnglishAiSection("离线词典", listOf(
                        listOf(entry.partOfSpeech, entry.phonetic).filter(String::isNotBlank).joinToString(" · "),
                        entry.translation, entry.definition,
                    ).filter(String::isNotBlank))))
                    turns = (previous + EnglishAiTurn(prompt, answer)).takeLast(STUDY_STORED_TURNS)
                    library.saveTurns(topic, turns)
                    memory.addRecord(memorySession, sourceAnswerScope, "answer", answer.plainText)
                    if (kind == "自由提问" && question.trim() == prompt.text) question = ""
                    return@launch
                }
                val answer = assistant.answer(
                    if (attachment != null) visionSettings else settings,
                    material,
                    prompt,
                    previous,
                    generalNotes,
                    goal,
                    attachment?.let { withContext(Dispatchers.IO) { studyImageData(it) } },
                    learningPreference = if (hasImage) "" else library.learningPreference(),
                )
                turns = (previous + EnglishAiTurn(prompt, answer)).takeLast(STUDY_STORED_TURNS)
                library.saveTurns(topic, turns)
                memory.addRecord(memorySession, sourceAnswerScope, "answer", answer.plainText)
                if (kind == "自由提问" && question.trim() == prompt.text) question = ""
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                StudyAgentDebug.failure(task, error.message.orEmpty())
                message = error.message ?: "AI 请求失败"
                retry = kind to text
            } finally {
                busy = false
            }
        }
    }

    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth()
                .then(if (inline) Modifier.fillMaxHeight() else Modifier.heightIn(max = 760.dp))
                .imePadding()
                .padding(horizontal = 20.dp),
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
                if (inline) TextButton(onClick = onDismiss) { Text(stringResource(R.string.study_ai_close)) }
                IconButton(onClick = { settingsOpen = true }) {
                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.study_ai_settings))
                }
                Box {
                    IconButton(onClick = { conversationMenuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.study_ai_more_actions))
                    }
                    DropdownMenu(
                        expanded = conversationMenuOpen,
                        onDismissRequest = { conversationMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.study_ai_clear_conversation)) },
                            enabled = turns.isNotEmpty() && !busy,
                            onClick = {
                                conversationMenuOpen = false
                                turns = emptyList()
                                library.saveTurns(topic, turns)
                                goal = ""
                                library.saveGoal(topic, goal)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("删除当前学习记忆") },
                            enabled = !busy,
                            onClick = { conversationMenuOpen = false; deleteMemoryConfirm = true },
                        )
                        DropdownMenuItem(
                            text = { Text("查看当前学习记忆") },
                            enabled = !busy,
                            onClick = { conversationMenuOpen = false; memoryOpen = true },
                        )
                    }
                }
            }
            Surface(color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("当前学习上下文", style = MaterialTheme.typography.labelMedium)
                    Text(contextLabel.ifBlank { if (passageText.isBlank()) "未选择资料" else "当前选文" },
                        style = MaterialTheme.typography.bodySmall)
                    if (contextLocation.isNotBlank()) Text(contextLocation, style = MaterialTheme.typography.bodySmall)
                    Text("会话：${topic.take(12)}", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (imageFile != null) {
                if (!removed) {
                    image?.let { Image(it.asImageBitmap(), "题目截图预览", Modifier.fillMaxWidth().height(96.dp)) }
                    Row {
                        TextButton(enabled = !busy, onClick = { useVision = !useVision }) {
                            Text(if (useVision) "改用文字" else "改用视觉")
                        }
                        TextButton(enabled = !busy, onClick = { visionSettingsOpen = true }) { Text("视觉设置") }
                        TextButton(enabled = !busy, onClick = { removed = true; ocrText = "" }) { Text("移除") }
                    }
                    if (!useVision) OutlinedTextField(ocrText, { ocrText = it }, maxLines = 3,
                        label = { Text(if (recognizing) "正在识别…" else "确认题目文字") }, modifier = Modifier.fillMaxWidth())
                }
                Row {
                    TextButton(enabled = !busy && !removed, onClick = { ask("先给提示", question) }) { Text("给我提示") }
                    TextButton(enabled = !busy && !removed && turns.isNotEmpty(), onClick = { ask("分步解法", question) }) {
                        Text("看分步解法")
                    }
                    onReplaceImage?.let { TextButton(enabled = !busy, onClick = it) { Text("重新框选") } }
                }
            }
            if (imageFile == null) onReplaceImage?.let { capture ->
                TextButton(enabled = !busy, onClick = capture) { Text("框选问 AI") }
            }
            if (searchDocument != null && imageFile == null) {
                TextButton(onClick = { sourcesOpen = true }) { Text(if (librarySearch) "问资料库" else "问本篇") }
            }
            if (imageFile != null || turns.isNotEmpty()) {
                OutlinedTextField(goal, {
                    goal = it.take(500)
                    library.saveGoal(topic, goal)
                }, label = { Text("学习目标") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (imageFile == null && turns.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                topic = library.newTopic(session)
                turns = emptyList()
                goal = ""
                question = ""
                message = ""
            }) { Text("新建题目") }
            if (passageText.isNotBlank()) Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                SelectionContainer {
                    Text(
                        passageText,
                        Modifier.fillMaxWidth().padding(14.dp),
                        maxLines = if (expanded) 14 else 3,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (passageText.isNotBlank()) TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起原文" else "展开原文")
            }
            if (passageText.isNotBlank() || showDictionary) androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showDictionary) {
                    OutlinedButton(onClick = { dictionaryOpen = true }) {
                        Text(stringResource(R.string.study_dictionary))
                    }
                    TextButton(onClick = { reviewOpen = true }) { Text("复习词汇") }
                    if (!generalNotes) TextButton(onClick = { preferenceOpen = true }) { Text("学习偏好") }
                }
                if (passageText.isNotBlank()) onOpenListening?.let { open ->
                    TextButton(enabled = !busy, onClick = open) { Text("朗读与练习") }
                }
                if (passageText.isNotBlank()) OutlinedButton(onClick = { ask(if (generalNotes) "总结笔记选文" else "自动讲解") }, enabled = !busy) {
                    Text(if (generalNotes) "总结选文" else "AI 讲解")
                }
            }
            HorizontalDivider()
            LazyColumn(
                Modifier.fillMaxWidth()
                    .weight(1f, fill = inline)
                    .then(if (inline) Modifier else Modifier.heightIn(max = 390.dp)),
                state = conversationScroll,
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
                        TextButton(onClick = { pendingSave = ocrText.ifBlank { passageText } to "## ${turn.question.label}\n\n${turn.answer.plainText}" }) {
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
            retry?.let { (kind, text) ->
                TextButton(enabled = !busy, onClick = { ask(kind, text) }) { Text("重试") }
            }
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
            if (routeStatus.isNotBlank()) Text(routeStatus, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = { ask("自由提问", question) },
                    enabled = question.isNotBlank() && !busy) { Text("发送") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    if (inline) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            content()
        }
    } else ModalBottomSheet(onDismissRequest = onDismiss) { content() }

    if (sourcesOpen && searchDocument != null) androidx.compose.runtime.key(sourceAnswerScope) {
        StudySourcesDialog(
            settings, assistant, searchDocument,
            onDismiss = { sourcesOpen = false },
            onOpen = { excerpt -> sourcesOpen = false; onOpenExcerpt?.invoke(excerpt) },
            librarySearch = librarySearch,
            answerScope = sourceAnswerScope,
        )
    }

    if (dictionaryOpen) EnglishDictionaryDialog(
        initial = dictionaryStudyTerm(passage.selection).orEmpty(),
        quote = passage.selection,
        passage = passage,
        source = vocabularySource,
        onDismiss = { dictionaryOpen = false },
        onSave = { entry, quote ->
            pendingSave = quote to entry.noteMarkdown()
        },
    )
    if (reviewOpen) VocabularyReviewDialog { reviewOpen = false }
    if (preferenceOpen) {
        var value by remember { mutableStateOf(library.learningPreference()) }
        AlertDialog(
            onDismissRequest = { preferenceOpen = false },
            title = { Text("学习偏好") },
            text = {
                OutlinedTextField(value, { value = it.take(500) }, Modifier.fillMaxWidth(),
                    label = { Text("英语水平与讲解方式") }, maxLines = 5)
            },
            confirmButton = {
                TextButton(onClick = {
                    library.saveLearningPreference(value)
                    memory.saveProfile("learning_preference", value)
                    preferenceOpen = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { preferenceOpen = false }) { Text("取消") } },
        )
    }

    if (settingsOpen) EnglishAiSettingsDialog(
        initial = settings,
        preferences = preferences,
        assistant = assistant,
        close = { settingsOpen = false },
        onSaved = { settings = it; settingsOpen = false },
    )
    if (visionSettingsOpen) EnglishAiSettingsDialog(
        initial = visionSettings, preferences = visionPreferences, assistant = assistant,
        close = { visionSettingsOpen = false },
        onSaved = { visionSettings = it; visionSettingsOpen = false },
        vision = true,
    )
    pendingSave?.let { (quote, answer) ->
        AlertDialog(
            onDismissRequest = { pendingSave = null },
            title = { Text("确认保存笔记") },
            text = { Text("将当前回答和原文保存到学习笔记。") },
            confirmButton = { TextButton(onClick = {
                pendingSave = null
                val memorySession = memory.upsertSession(sourceAnswerScope, topic, StudyTask.NOTE_ORGANIZATION.name, goal)
                memory.addRecord(memorySession, sourceAnswerScope,
                    if (quote.trim().matches(Regex(".*[.!?。！？].*"))) "sentence_card" else "note", JSONObject()
                    .put("quote", quote).put("answer", answer).toString())
                onSaveAnswer(quote, answer)
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { pendingSave = null }) { Text("取消") } },
        )
    }
    if (deleteMemoryConfirm) AlertDialog(
        onDismissRequest = { deleteMemoryConfirm = false },
        title = { Text("删除当前学习记忆") },
        text = { Text("将删除当前资料的结构化学习记录和本地助手会话。") },
        confirmButton = {
            TextButton(onClick = {
                deleteMemoryConfirm = false
                memory.deleteMaterial(sourceAnswerScope)
                library.saveSourceAnswer(sourceAnswerScope, null)
                turns = emptyList()
                library.saveTurns(topic, turns)
                message = "当前学习记忆已删除"
            }) { Text("删除") }
        },
        dismissButton = { TextButton(onClick = { deleteMemoryConfirm = false }) { Text("取消") } },
    )
    if (memoryOpen) {
        val records = remember(memoryOpen, sourceAnswerScope) { memory.recordsForMaterial(sourceAnswerScope) }
        AlertDialog(
            onDismissRequest = { memoryOpen = false },
            title = { Text("当前学习记忆") },
            text = {
                if (records.isEmpty()) Text("当前没有保存的学习记录。") else Column {
                    records.take(12).forEach { record ->
                        Text("${record.type} · ${record.payload.take(100)}", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { memoryOpen = false }) { Text("关闭") } },
        )
    }
}

private const val EnglishPassageLimit = 16_000

@Composable
internal fun EnglishAnswer(answer: EnglishAiAnswer) {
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
    vision: Boolean = false,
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
        title = { Text(if (vision) "视觉模型设置" else "AI 设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("使用 OpenAI 兼容的 Chat Completions 接口。远程服务请用 HTTPS，本机或局域网服务可用 HTTP。API 密钥可留空。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(url, { url = it }, label = { Text("API 地址") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(model, { model = it }, label = { Text("模型名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(key, { key = it }, label = { Text("API 密钥（可选）") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            assistant.test(settings, if (vision) visionTestImage() else null)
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
