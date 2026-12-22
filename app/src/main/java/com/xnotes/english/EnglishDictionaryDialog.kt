package com.xnotes.english

import android.speech.tts.TextToSpeech
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.xnotes.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import android.provider.OpenableColumns
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import org.json.JSONObject

@Composable
internal fun EnglishDictionaryDialog(
    initial: String,
    quote: String,
    source: StudySource?,
    onDismiss: () -> Unit,
    onSave: (EnglishDictionaryEntry, String) -> Unit,
    passage: EnglishPassage = EnglishPassage(quote),
    inlineWide: Boolean = false,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dictionary = remember(context) { EnglishDictionary(context) }
    val scope = rememberCoroutineScope()
    var term by remember(initial) { mutableStateOf(initial) }
    var searched by remember(initial) { mutableStateOf(initial) }
    var match by remember(initial) { mutableStateOf<EnglishDictionaryMatch?>(null) }
    val entry = match?.entry
    var useSource by remember(initial) { mutableStateOf(initial.isNotBlank()) }
    var packs by remember { mutableStateOf<List<DictionaryPack>>(emptyList()) }
    var managing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<DictionaryPack?>(null) }
    var importJob by remember { mutableStateOf<Job?>(null) }
    val importProgress = remember { MutableStateFlow(0) }
    val importedRows by importProgress.collectAsState()
    var packVersion by remember { mutableStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var lookupFailed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var importVersion by remember { mutableStateOf(0) }
    var savingCard by remember { mutableStateOf(false) }
    var confirmCard by remember { mutableStateOf(false) }
    var cardMessage by remember(entry) { mutableStateOf("") }
    val assistant = remember { EnglishStudyAi() }
    val memory = remember(context) { StudyMemoryStore(context) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiAnswer by remember(searched, importVersion) { mutableStateOf<EnglishAiAnswer?>(null) }
    var aiError by remember(searched, importVersion) { mutableStateOf(false) }
    var aiRequestMode by remember(searched, importVersion) { mutableStateOf("explain") }
    var customQuestion by remember(searched) { mutableStateOf("") }
    var customQuestionOpen by remember(searched) { mutableStateOf(false) }
    val selectedQuote = quote.takeIf { useSource }.orEmpty()
    fun saveCard() {
        val savedEntry = entry ?: return
        savingCard = true
        scope.launch {
            try {
                val example = if (selectedQuote.isNotBlank()) vocabularyExample(passage) else ""
                val added = withContext(Dispatchers.IO) {
                    StudyVocabulary(context).use {
                        it.add(savedEntry, source.takeIf { selectedQuote.isNotBlank() }, selectedQuote, example)
                    }
                }
                cardMessage = if (added) context.getString(R.string.study_dictionary_added)
                else context.getString(R.string.study_dictionary_already_saved)
                if (added && source != null) {
                    val materialId = EnglishLibrary(context).material(source.uri)
                    val sessionId = memory.upsertSession(materialId, selectedQuote, StudyTask.WORD_LOOKUP.name)
                    memory.addRecord(sessionId, materialId, "vocabulary_card",
                        JSONObject().put("word", savedEntry.word).put("quote", selectedQuote)
                            .put("example", example).toString())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                cardMessage = context.getString(R.string.study_dictionary_save_failed)
            } finally { savingCard = false }
        }
    }
    fun requestAi(mode: String) {
        if (!aiBusy) {
            val lookup = searched
            val ownQuestion = customQuestion.trim()
            if (mode == "custom" && ownQuestion.isBlank()) return
            aiBusy = true
            aiError = false
            aiRequestMode = mode
            scope.launch {
                try {
                    val question = when (mode) {
                        "examples" -> EnglishQuestion(
                            "生成例句",
                            "请用单词 $lookup 生成两条例句并分别提供中文翻译。明确标注为 AI 自拟例句。",
                        )
                        "custom" -> EnglishQuestion("自由提问", ownQuestion)
                        else -> EnglishQuestion(
                            "词汇查询",
                            if (selectedQuote.isNotBlank() &&
                                dictionaryStudyTerm(passage.selection) != normalizeDictionaryTerm(lookup)
                            ) "说明 $lookup 和选文中词形的关系，并解释在该句中的含义。" else "",
                        )
                    }
                    aiAnswer = assistant.answer(
                        EnglishAiPreferences(context).read(),
                        if (selectedQuote.isNotBlank()) passage else EnglishPassage(lookup),
                        question,
                        emptyList(),
                        learningPreference = EnglishLibrary(context).learningPreference(),
                    )
                    if (mode == "custom" && ownQuestion == customQuestion.trim()) customQuestion = ""
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    aiError = true
                } finally {
                    aiBusy = false
                }
            }
        }
    }
    val lookUp = { query: String, keepSource: Boolean ->
        keyboard?.hide()
        term = query.trim()
        searched = term
        useSource = keepSource || (initial.isNotBlank() && dictionaryStudyTerm(searched) == initial)
        loading = true
        match = null
        importVersion++
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            failure = null
            importProgress.value = 0
            importJob = scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                            ?.take(120)?.takeIf(String::isNotBlank)
                            ?: context.getString(R.string.study_dictionary_custom_pack)
                        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取词库文件")
                        val csvInput = dictionaryCsvInput(input, name)
                        dictionary.importCsv(csvInput, name.substringBeforeLast('.')) { importProgress.value = it }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failure = error.localizedMessage.orEmpty()
                } finally {
                    importing = false
                    importJob = null
                    packVersion++
                }
            }
        }
    }

    var showSearch by remember(initial) { mutableStateOf(initial.isBlank()) }
    var menuOpen by remember { mutableStateOf(false) }
    var audioRequested by remember { mutableStateOf(false) }
    var speechEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var speechReady by remember { mutableStateOf(false) }
    var speechError by remember(searched) { mutableStateOf(false) }
    if (audioRequested) {
        DisposableEffect(context) {
            val speech = TextToSpeech(context) { status ->
                scope.launch {
                    speechReady = status == TextToSpeech.SUCCESS &&
                        (speechEngine?.setLanguage(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED) >=
                        TextToSpeech.LANG_AVAILABLE
                    speechError = !speechReady
                }
            }
            speechEngine = speech
            onDispose { speech.shutdown() }
        }
        LaunchedEffect(speechReady) {
            if (speechReady) {
                val word = entry?.word ?: return@LaunchedEffect
                speechError = speechEngine?.speak(word, TextToSpeech.QUEUE_FLUSH, null, word) != TextToSpeech.SUCCESS
            }
        }
    }

    var changingPack by remember { mutableStateOf(false) }
    val updatePack = { action: () -> Unit ->
        changingPack = true
        failure = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                packVersion++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.localizedMessage.orEmpty()
            } finally {
                changingPack = false
            }
        }
    }
    LaunchedEffect(packVersion) {
        try {
            packs = withContext(Dispatchers.IO) { dictionary.packs() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = error.localizedMessage.orEmpty()
        }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(searched, importVersion, packVersion) {
        loading = true
        match = null
        lookupFailed = false
        scroll.scrollTo(0)
        try {
            match = withContext(Dispatchers.IO) {
                searched.takeIf(String::isNotEmpty)?.let(dictionary::lookup)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            lookupFailed = true
        } finally {
            loading = false
        }
    }

    val close = { if (!importing) onDismiss() }
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 840
    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth()
                .then(if (wide || inlineWide) Modifier.fillMaxHeight() else Modifier)
                .padding(horizontal = 24.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.study_dictionary),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(enabled = !importing && !aiBusy, onClick = {
                    val wasShowingSearch = showSearch
                    showSearch = !wasShowingSearch
                    if (wasShowingSearch) {
                        term = searched
                        keyboard?.hide()
                    }
                }) { Icon(Icons.Default.Search, stringResource(R.string.study_dictionary_find)) }
                IconButton(enabled = !importing, onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.study_dictionary_options))
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.study_dictionary_manage)) },
                            enabled = !aiBusy,
                            onClick = { menuOpen = false; managing = true },
                        )
                    }
                }
                IconButton(enabled = !importing, onClick = close) {
                    Icon(Icons.Default.Close, stringResource(R.string.study_dictionary_close))
                }
            }
            if (showSearch) {
                OutlinedTextField(
                    term, { term = it.take(128) }, Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    enabled = !importing && !aiBusy, singleLine = true,
                    label = { Text(stringResource(R.string.study_dictionary_term)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (term.isNotBlank()) lookUp(term, useSource && term.trim() == searched)
                    }),
                    trailingIcon = {
                        IconButton(
                            enabled = !importing && !aiBusy && term.isNotBlank(),
                            onClick = { lookUp(term, useSource && term.trim() == searched) },
                        ) { Icon(Icons.Default.Search, stringResource(R.string.study_dictionary_find)) }
                    },
                )
            }
            HorizontalDivider()
            Column(
                (if (wide || inlineWide) Modifier.weight(1f) else Modifier.heightIn(max = 320.dp))
                    .verticalScroll(scroll).padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    importing -> Text(stringResource(R.string.study_dictionary_importing))
                    failure != null -> Text(
                        stringResource(R.string.study_dictionary_import_failed, failure.orEmpty()),
                        color = MaterialTheme.colorScheme.error,
                    )
                    loading -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.study_dictionary_loading))
                    }
                    lookupFailed -> Text(stringResource(R.string.study_dictionary_lookup_failed))
                }
                val result = entry
                if (!importing && !loading && result != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(result.word, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                        IconButton(enabled = !audioRequested || speechReady || speechError, onClick = {
                            if (!audioRequested) {
                                audioRequested = true
                            } else if (speechReady) {
                                speechError = speechEngine?.speak(result.word, TextToSpeech.QUEUE_FLUSH, null, result.word) != TextToSpeech.SUCCESS
                            } else {
                                speechError = true
                            }
                        }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.study_dictionary_pronounce)) }
                    }
                    if (speechError) Text(stringResource(R.string.study_dictionary_voice_unavailable),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    val details = listOf(result.phonetic, result.partOfSpeech).filter(String::isNotBlank)
                    if (details.isNotEmpty()) Text(details.joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DictionaryMetadata(result)
                    if (result.word != normalizeDictionaryTerm(searched)) {
                        Text(stringResource(R.string.study_dictionary_matching_form, searched),
                            style = MaterialTheme.typography.labelLarge)
                    }
                    match?.relatedBaseForm?.let { base ->
                        FilledTonalButton(
                            enabled = !aiBusy && !savingCard,
                            onClick = { lookUp(base, useSource) },
                        ) { Text(stringResource(R.string.study_dictionary_base_form, base)) }
                    }
                    DictionaryMeanings(result)
                    val example = remember(selectedQuote, passage) {
                        if (selectedQuote.isNotBlank()) vocabularyExample(passage) else ""
                    }
                    if (example.isNotBlank() && example != selectedQuote) {
                        DictionaryDetails(R.string.study_dictionary_example, example)
                    }
                    if (selectedQuote.isNotBlank()) DictionaryQuote(selectedQuote)
                } else if (!loading && !importing && !lookupFailed && searched.isNotBlank()) {
                    Text(stringResource(R.string.study_dictionary_miss))
                }
                if (aiError) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.study_dictionary_ai_failed), Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !aiBusy, onClick = { requestAi(aiRequestMode) }) {
                        Text(stringResource(R.string.study_dictionary_ai_retry))
                    }
                }
                aiAnswer?.let {
                    if (aiRequestMode == "examples") {
                        Text(stringResource(R.string.study_dictionary_ai_generated_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary)
                    }
                    EnglishAnswer(it)
                }
            }
            if (!loading && !importing && searched.isNotBlank() && term.trim() == searched) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        enabled = !aiBusy,
                        onClick = { requestAi("explain") },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(when {
                            aiBusy -> R.string.study_dictionary_ai_loading
                            selectedQuote.isNotBlank() -> R.string.study_dictionary_ai_context
                            else -> R.string.study_dictionary_ai
                        }))
                    }
                    OutlinedButton(
                        enabled = !aiBusy,
                        onClick = { customQuestionOpen = !customQuestionOpen },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.study_dictionary_ask_own)) }
                }
                TextButton(enabled = !aiBusy, onClick = { requestAi("examples") }) {
                    Text(stringResource(R.string.study_dictionary_ai_examples))
                }
                if (customQuestionOpen) OutlinedTextField(
                    value = customQuestion,
                    onValueChange = { customQuestion = it.take(AI_QUESTION_LIMIT) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.study_dictionary_own_question)) },
                    placeholder = { Text(stringResource(R.string.study_dictionary_own_question_hint)) },
                    maxLines = 3,
                    enabled = !aiBusy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { requestAi("custom") }),
                    trailingIcon = {
                        IconButton(enabled = !aiBusy && customQuestion.isNotBlank(),
                            onClick = { requestAi("custom") }) {
                            Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.study_dictionary_send_question))
                        }
                    },
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    modifier = Modifier.weight(1f),
                    enabled = entry != null && !savingCard,
                    onClick = {
                        confirmCard = true
                    },
                ) { Text(stringResource(R.string.study_dictionary_review)) }
                OutlinedButton(enabled = !importing && !loading && entry != null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        entry?.let { onSave(it, selectedQuote) }
                        onDismiss()
                    },
                ) { Text(stringResource(R.string.study_dictionary_save)) }
            }
            if (cardMessage.isNotBlank()) {
                Text(cardMessage, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirmCard) AlertDialog(
        onDismissRequest = { confirmCard = false },
        title = { Text("确认创建复习卡") },
        text = { Text("将当前词汇加入复习队列，并保留原文引用。") },
        confirmButton = { TextButton(onClick = { confirmCard = false; saveCard() }) { Text("创建") } },
        dismissButton = { TextButton(onClick = { confirmCard = false }) { Text("取消") } },
    )
    if (inlineWide) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) { content() }
    } else Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            if (wide) window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            else window?.setBackgroundDrawableResource(android.R.color.transparent)
        }
        Box(Modifier.fillMaxSize(), contentAlignment = if (wide) Alignment.CenterEnd else Alignment.BottomCenter) {
            Surface(
            Modifier.widthIn(max = if (wide) 432.dp else 640.dp).fillMaxWidth()
                .then(if (wide) Modifier.fillMaxHeight() else Modifier.heightIn(max = (config.screenHeightDp * 0.82f).dp)),
                shape = if (wide) MaterialTheme.shapes.extraLarge else
                    RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 12.dp,
            ) { content() }
        }
    }
    if (managing) AlertDialog(
        onDismissRequest = { if (!importing && !changingPack) managing = false },
        title = { Text(stringResource(R.string.study_dictionary_manage)) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.study_dictionary_bundled, EnglishDictionary.BUNDLED_COUNT),
                    style = MaterialTheme.typography.titleSmall)
                for (pack in packs) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pack.name ?: stringResource(R.string.study_dictionary_legacy_pack))
                            Text(stringResource(R.string.study_dictionary_count, pack.count),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = pack.enabled, enabled = !importing && !changingPack,
                            onCheckedChange = { enabled -> updatePack { dictionary.setEnabled(pack.id, enabled) } })
                    }
                    TextButton(enabled = !importing && !changingPack, onClick = { deleting = pack }) {
                        Text(stringResource(R.string.delete))
                    }
                }
                if (importing) Text(stringResource(R.string.study_dictionary_import_progress, importedRows))
                failure?.let { Text(stringResource(R.string.study_dictionary_import_failed, it),
                    color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (importing) TextButton(onClick = { importJob?.cancel() }) {
                Text(stringResource(R.string.cancel))
            } else TextButton(enabled = !changingPack, onClick = { picker.launch(arrayOf("*/*")) }) {
                Text(stringResource(R.string.study_dictionary_import))
            }
        },
        dismissButton = {
            TextButton(enabled = !importing && !changingPack, onClick = { managing = false }) {
                Text(stringResource(R.string.study_dictionary_close))
            }
        },
    )
    deleting?.let { pack ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete)) },
            text = { Text(stringResource(R.string.study_dictionary_delete_pack,
                pack.name ?: stringResource(R.string.study_dictionary_legacy_pack))) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    updatePack { dictionary.deletePack(pack.id) }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun DictionaryDefinition(definition: String) {
    var expanded by remember(definition) { mutableStateOf(false) }
    var overflows by remember(definition) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            definition,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.study_dictionary_less else R.string.study_dictionary_more))
            }
        }
    }
}

@Composable
private fun DictionaryMeanings(entry: EnglishDictionaryEntry) {
    val senses = remember(entry) { dictionarySenses(entry) }
    var expanded by remember(entry.word) { mutableStateOf(false) }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.study_dictionary_meanings),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (if (expanded) senses else senses.take(4)).forEachIndexed { index, sense ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Text("${index + 1}.", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                    if (sense.partOfSpeech.isNotBlank()) {
                                        Text(sense.partOfSpeech, style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (sense.translation.isNotBlank()) {
                                        Text(sense.translation, style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                    }
                                }
                                if (sense.definition.isNotBlank()) {
                                    Text(sense.definition, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            if (senses.size > 4) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.study_dictionary_less else R.string.study_dictionary_more))
                }
            }
        }
    }
}

@Composable
private fun DictionaryMetadata(entry: EnglishDictionaryEntry) {
    if (entry.collinsStars == 0 && !entry.oxford3000 && entry.tags.isBlank() &&
        entry.bncRank == 0 && entry.frequencyRank == 0) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (entry.collinsStars > 0) DictionaryMetadataBadge(
                stringResource(R.string.study_dictionary_collins, "★".repeat(entry.collinsStars)),
            )
            if (entry.oxford3000) DictionaryMetadataBadge(stringResource(R.string.study_dictionary_oxford3000))
        }
        if (entry.tags.isNotBlank()) Text(
            stringResource(R.string.study_dictionary_tags, entry.tags.uppercase(Locale.ROOT).replace(" ", " · ")),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val ranks = listOfNotNull(
            entry.bncRank.takeIf { it > 0 }?.let { stringResource(R.string.study_dictionary_bnc_rank, it) },
            entry.frequencyRank.takeIf { it > 0 }?.let { stringResource(R.string.study_dictionary_frequency_rank, it) },
        )
        if (ranks.isNotEmpty()) Text(
            ranks.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DictionaryMetadataBadge(label: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(label, Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun DictionaryDetails(label: Int, value: String) {
    var open by remember(label, value) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) {
        Text((if (open) "▾ " else "▸ ") + stringResource(label))
    }
    if (open) SelectionContainer { DictionaryDefinition(value) }
}

@Composable
private fun DictionaryQuote(quote: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.study_dictionary_selected_text), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
            SelectionContainer {
                Text(quote, Modifier.fillMaxWidth().padding(12.dp), maxLines = 3,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}
