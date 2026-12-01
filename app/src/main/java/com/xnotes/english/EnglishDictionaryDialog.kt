package com.xnotes.english

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xnotes.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EnglishDictionaryDialog(
    initial: String,
    quote: String,
    source: StudySource?,
    onDismiss: () -> Unit,
    onSave: (EnglishDictionaryEntry, String) -> Unit,
    passage: EnglishPassage = EnglishPassage(quote),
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
    var count by remember { mutableStateOf<Int?>(null) }
    var starterCount by remember { mutableStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var lookupFailed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var importVersion by remember { mutableStateOf(0) }
    var savingCard by remember { mutableStateOf(false) }
    var cardMessage by remember(entry) { mutableStateOf("") }
    val assistant = remember { EnglishStudyAi() }
    var aiBusy by remember { mutableStateOf(false) }
    var aiAnswer by remember(searched, importVersion) { mutableStateOf<EnglishAiAnswer?>(null) }
    var aiError by remember(searched, importVersion) { mutableStateOf(false) }
    val selectedQuote = quote.takeIf { useSource }.orEmpty()
    val lookUp = { query: String, keepSource: Boolean ->
        keyboard?.hide()
        term = query.trim()
        searched = term
        useSource = keepSource || (initial.isNotBlank() && dictionaryStudyTerm(searched) == initial)
        importVersion++
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            failure = null
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取词库文件")
                        dictionary.importCsv(input)
                    }
                    lookUp(term, useSource && term.trim() == searched)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failure = error.localizedMessage.orEmpty()
                } finally {
                    importing = false
                }
            }
        }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(searched, importVersion) {
        loading = true
        match = null
        lookupFailed = false
        scroll.scrollTo(0)
        try {
            val (size, starterSize, result) = withContext(Dispatchers.IO) {
                Triple(dictionary.entryCount(), dictionary.starterCount(),
                    searched.takeIf(String::isNotEmpty)?.let(dictionary::lookup))
            }
            count = size
            starterCount = starterSize
            match = result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            lookupFailed = true
        } finally {
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        title = { Text(stringResource(R.string.study_dictionary)) },
        text = {
            Column(
                Modifier.verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    term, { term = it.take(128) }, Modifier.fillMaxWidth(),
                    enabled = !importing && !aiBusy, singleLine = true,
                    label = { Text(stringResource(R.string.study_dictionary_term)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (term.isNotBlank()) lookUp(term, useSource && term.trim() == searched)
                    }),
                )
                TextButton(
                    enabled = !importing && !aiBusy && term.isNotBlank(),
                    onClick = { lookUp(term, useSource && term.trim() == searched) },
                ) {
                    Text(stringResource(R.string.study_dictionary_find))
                }
                TextButton(enabled = !importing && !aiBusy, onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text(stringResource(if ((count ?: 0) == 0) R.string.study_dictionary_import else R.string.study_dictionary_replace))
                }
                when {
                    importing -> Text(stringResource(R.string.study_dictionary_importing))
                    failure != null -> Text(
                        stringResource(R.string.study_dictionary_import_failed, failure.orEmpty()),
                        color = MaterialTheme.colorScheme.error,
                    )
                    loading -> Text(stringResource(R.string.study_dictionary_loading))
                    lookupFailed -> Text(stringResource(R.string.study_dictionary_lookup_failed))
                    count == 0 -> Text(stringResource(R.string.study_dictionary_starter, starterCount))
                    else -> Text(stringResource(R.string.study_dictionary_count, count ?: 0))
                }
                val result = entry
                if (!importing && !loading && result != null) {
                    Text(result.word, style = MaterialTheme.typography.titleMedium)
                    if (result.word != normalizeDictionaryTerm(searched)) {
                        Text(stringResource(R.string.study_dictionary_matching_form, searched))
                    }
                    match?.relatedBaseForm?.let { base ->
                        TextButton(
                            enabled = !aiBusy && !savingCard,
                            onClick = { lookUp(base, useSource) },
                        ) { Text(stringResource(R.string.study_dictionary_base_form, base)) }
                    }
                    listOf(result.phonetic, result.partOfSpeech)
                        .filter(String::isNotBlank).forEach { Text(it) }
                    if (result.translation.isNotBlank()) DictionaryDefinition(result.translation)
                    if (result.definition.isNotBlank()) DictionaryDefinition(result.definition)
                    TextButton(enabled = !savingCard, onClick = {
                        savingCard = true
                        scope.launch {
                            try {
                                val added = withContext(Dispatchers.IO) {
                                    StudyVocabulary(context).use {
                                        val example = if (selectedQuote.isNotBlank()) vocabularyExample(passage) else ""
                                        it.add(result, source.takeIf { selectedQuote.isNotBlank() }, selectedQuote, example)
                                    }
                                }
                                cardMessage = if (added) "已加入复习" else "已收藏"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                cardMessage = "无法保存词汇卡片"
                            } finally {
                                savingCard = false
                            }
                        }
                    }) { Text("收藏词汇") }
                    if (cardMessage.isNotBlank()) Text(cardMessage)
                } else if (!loading && !importing && !lookupFailed && searched.isNotBlank()) {
                    Text(stringResource(R.string.study_dictionary_miss))
                }
                if (!loading && !importing && searched.isNotBlank() && term.trim() == searched) {
                    TextButton(enabled = !aiBusy, onClick = {
                        val lookup = searched
                        aiBusy = true
                        aiError = false
                        scope.launch {
                            try {
                                aiAnswer = assistant.answer(
                                    EnglishAiPreferences(context).read(),
                                    if (selectedQuote.isNotBlank()) passage else EnglishPassage(lookup),
                                    EnglishQuestion(
                                        "词汇查询",
                                    text = if (selectedQuote.isNotBlank() &&
                                            dictionaryStudyTerm(passage.selection) != normalizeDictionaryTerm(lookup)
                                        ) "说明 $lookup 和选文中词形的关系，并解释在该句中的含义。" else "",
                                    ),
                                    emptyList(),
                                    learningPreference = EnglishLibrary(context).learningPreference(),
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                aiError = true
                            } finally {
                                aiBusy = false
                            }
                        }
                    }) {
                        Text(stringResource(when {
                            aiBusy -> R.string.study_dictionary_ai_loading
                            selectedQuote.isNotBlank() -> R.string.study_dictionary_ai_context
                            else -> R.string.study_dictionary_ai
                        }))
                    }
                    if (aiError) Text(stringResource(R.string.study_dictionary_ai_failed), color = MaterialTheme.colorScheme.error)
                    aiAnswer?.let { EnglishAnswer(it) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !importing && !loading && entry != null, onClick = {
                entry?.let { onSave(it, selectedQuote) }
                onDismiss()
            }) { Text(stringResource(R.string.study_dictionary_save)) }
        },
        dismissButton = {
            TextButton(enabled = !importing, onClick = onDismiss) {
                Text(stringResource(R.string.study_dictionary_close))
            }
        },
    )
}

@Composable
private fun DictionaryDefinition(definition: String) {
    var expanded by remember(definition) { mutableStateOf(false) }
    var overflows by remember(definition) { mutableStateOf(false) }
    Text(
        definition,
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
