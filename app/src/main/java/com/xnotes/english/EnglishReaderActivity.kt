package com.xnotes.english

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.text.Html
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.graphics.Typeface
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.compose.ui.viewinterop.AndroidView
import com.xnotes.EditorActivity
import com.xnotes.core.util.Paths
import com.xnotes.settings.CornerStyle
import com.xnotes.ui.theme.Palette
import com.xnotes.ui.theme.XnotesTheme
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class EnglishSection(val title: String, val text: String)

data class EnglishDocument(val title: String, val sections: List<EnglishSection>) {
    val text = sections.joinToString("\n\n") { section ->
        if (section.title.isBlank()) section.text else "${section.title}\n\n${section.text}"
    }
    val chapterOffsets = buildList {
        var offset = 0
        for (section in sections) {
            add(offset)
            offset += section.text.length + (if (section.title.isBlank()) 0 else section.title.length + 2) + 2
        }
    }
    val partOffsets = buildList {
        for ((index, start) in chapterOffsets.withIndex()) {
            add(start)
            val end = chapterOffsets.getOrNull(index + 1) ?: text.length
            var offset = start
            while (end - offset > 24_000) {
                val limit = offset + 24_000
                val paragraph = text.lastIndexOf("\n\n", limit)
                val space = text.lastIndexOf(' ', limit)
                offset = when {
                    paragraph > offset + 12_000 -> paragraph + 2
                    space > offset + 12_000 -> space + 1
                    else -> limit
                }
                add(offset)
            }
        }
    }
}

private const val ENGLISH_STUDY_ACTION = 0x584e
internal const val ENGLISH_SOURCE_SCHEME = "xnotes-source:"
private const val EXTRA_SOURCE_OFFSET = "english_source_offset"
private const val EXTRA_SOURCE_QUOTE = "english_source_quote"

class EnglishReaderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        val name = documentName(uri) ?: "English material"
        setContent {
            XnotesTheme(Palette.DEFAULT, CornerStyle.ROUNDED) {
                EnglishReaderScreen(uri, name, intent.getIntExtra(EXTRA_SOURCE_OFFSET, -1),
                    intent.getStringExtra(EXTRA_SOURCE_QUOTE), onClose = ::finish)
            }
        }
    }

    private fun documentName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EnglishReaderScreen(uri: Uri, name: String, initialOffset: Int, initialQuote: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val readerPadding = with(LocalDensity.current) { 28.dp.roundToPx() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val library = remember(context) { EnglishLibrary(context) }
    val material = remember(uri) { library.material(uri.toString()) }
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    var notesOpen by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var readerView by remember { mutableStateOf<TextView?>(null) }
    var jump by remember { mutableStateOf(initialOffset.takeIf { it >= 0 } ?: library.position(material)) }
    var chapterPicker by remember { mutableStateOf(false) }
    var part by remember(uri) { mutableStateOf(0) }
    val readerTextColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val highlightColor = MaterialTheme.colorScheme.tertiaryContainer.toArgb()
    val citationHighlight = remember(highlightColor) { BackgroundColorSpan(highlightColor) }
    var citationRange by remember(uri) { mutableStateOf<IntRange?>(null) }
    var loading by remember(uri) { mutableStateOf(true) }
    var document by remember(uri) { mutableStateOf<EnglishDocument?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var passage by remember(uri) { mutableStateOf(EnglishPassage("")) }
    var sourceOffset by remember(uri) { mutableStateOf(-1) }
    var sourceEnd by remember(uri) { mutableStateOf(-1) }
    val selection = passage.selection
    var assistantOpen by remember(uri) { mutableStateOf(false) }
    var dictionarySelection by remember(uri) { mutableStateOf<Pair<StudySource, EnglishPassage>?>(null) }
    var selectionActionsOpen by remember { mutableStateOf(false) }
    var saveConfirm by remember { mutableStateOf(false) }

    val readAloud: () -> Unit = { listening = true }
    fun source(quote: String): StudySource {
        val chapters = document?.chapterOffsets.orEmpty()
        val startChapter = chapters.indexOfLast { it <= sourceOffset }.coerceAtLeast(0)
        val endChapter = chapters.indexOfLast { it < sourceEnd }.coerceAtLeast(startChapter)
        return StudySource(uri.toString(), StudyRange(startChapter, sourceOffset, endChapter, sourceEnd), quote)
    }
    fun goTo(offset: Int, quote: String? = null) {
        citationRange = quote?.takeIf(String::isNotEmpty)?.let { offset until offset + it.length }
        part = (document?.partOffsets?.indexOfLast { it <= offset } ?: 0).coerceAtLeast(0)
        jump = offset
    }
    fun openExcerpt(excerpt: StudyExcerpt) {
        val text = document?.text ?: return
        assistantOpen = false
        val offset = relocateStudyQuote(text, excerpt.text, excerpt.range.start)
        if (offset != null) goTo(offset, excerpt.text)
        else scope.launch { snackbar.showSnackbar("原文已修改，找不到唯一匹配的引用。") }
    }
    suspend fun searchDocument(question: String): List<StudyExcerpt> {
        val book = document ?: return emptyList()
        return searchIndexedBook(File(context.cacheDir, "study-fts-v1-$material.db"), book, question)
    }
    fun expandSelection(paragraph: Boolean) {
        val view = readerView ?: return
        val value = view.text as? android.text.Spannable ?: return
        val base = document?.partOffsets?.getOrNull(part) ?: return
        val range = expandStudyText(value.toString(), sourceOffset - base, sourceEnd - base, paragraph)
        if (!range.isEmpty()) android.text.Selection.setSelection(value, range.first, range.last + 1)
    }
    fun saveNote(quote: String, answer: String) {
        runCatching {
            openEnglishNote(context, document?.title ?: name, quote, answer,
                linkedSource = source(quote).takeIf { quote.isNotBlank() && sourceOffset >= 0 })
        }.onFailure { scope.launch { snackbar.showSnackbar("无法保存学习笔记。") } }
    }
    LaunchedEffect(readerView, material) {
        val view = readerView ?: return@LaunchedEffect
        snapshotFlow { scroll.value }.collect { y ->
            if (jump < 0) view.layout?.let { layout ->
                val start = document?.partOffsets?.getOrNull(part) ?: 0
                library.savePosition(material, start + layout.getLineStart(layout.getLineForVertical((y - readerPadding).coerceAtLeast(0))))
            }
        }
    }

    LaunchedEffect(uri) {
        loading = true
        try {
            val value = withContext(Dispatchers.IO) { loadEnglishDocument(context, uri, name) }
            document = value
            val target = if (initialQuote == null) jump else relocateStudyQuote(value.text, initialQuote, initialOffset)
            goTo((target ?: library.position(material)).coerceAtLeast(0), initialQuote.takeIf { target != null })
            if (target == null) scope.launch { snackbar.showSnackbar("原文已修改，找不到唯一匹配的引用。") }
            error = null
        } catch (failure: Exception) {
            error = failure.message ?: "无法读取英语资料"
        } finally {
            loading = false
        }
    }

    BackHandler(assistantOpen || (wide && dictionarySelection != null)) {
        if (wide && dictionarySelection != null) dictionarySelection = null else assistantOpen = false
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(document?.title ?: name.substringBeforeLast('.'), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (selection.isBlank()) "英语精读" else "已选中 ${selection.length} 个字符",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回资料库")
                    }
                },
                actions = {
                    if ((document?.sections?.size ?: 0) > 1) TextButton(onClick = { chapterPicker = true }) { Text("目录") }
                    TextButton(onClick = { notesOpen = !notesOpen; assistantOpen = false; dictionarySelection = null }) { Text("本篇笔记") }
                    TextButton(onClick = { assistantOpen = true; notesOpen = false; dictionarySelection = null }) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI 助手")
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                error != null -> Text(error.orEmpty(), Modifier.align(Alignment.Center).padding(28.dp),
                    color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                document != null -> Row(Modifier.fillMaxSize()) {
                  Column(Modifier.weight(1f)) {
                    val book = checkNotNull(document)
                    val partStart = book.partOffsets[part]
                    val partEnd = book.partOffsets.getOrNull(part + 1) ?: book.text.length
                    val partText = remember(book, part) { book.text.substring(partStart, partEnd) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        if (book.partOffsets.size > 1) {
                            TextButton(enabled = part > 0, onClick = { goTo(book.partOffsets[part - 1]) }) { Text("上一节") }
                            Text("${part + 1} / ${book.partOffsets.size}", style = MaterialTheme.typography.bodySmall)
                            TextButton(enabled = part < book.partOffsets.lastIndex,
                                onClick = { goTo(book.partOffsets[part + 1]) }) { Text("下一节") }
                        }
                    }
                    HorizontalDivider()
                    Box(
                        Modifier.weight(1f).fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .verticalScroll(scroll)
                            .padding(horizontal = 42.dp, vertical = 28.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                    AndroidView(
                        factory = { viewContext ->
                            object : TextView(viewContext) {
                                override fun onSelectionChanged(selStart: Int, selEnd: Int) {
                                    super.onSelectionChanged(selStart, selEnd)
                                    val content = text ?: return
                                    val start = minOf(selStart, selEnd)
                                    val end = maxOf(selStart, selEnd)
                                    if (start < 0 || end > content.length || start == end) return
                                    val current = document ?: return
                                    val base = current.partOffsets[part]
                                    sourceOffset = base + start
                                    sourceEnd = base + end
                                    passage = EnglishPassage(
                                        content.subSequence(start, end).toString().trim(),
                                        current.text.substring((sourceOffset - 800).coerceAtLeast(0), sourceOffset),
                                        current.text.substring(sourceEnd, (sourceEnd + 800).coerceAtMost(current.text.length)),
                                    )
                                }
                            }.apply {
                                readerView = this
                                textSize = 21f
                                typeface = Typeface.SERIF
                                setTextColor(readerTextColor)
                                setLineSpacing(11f, 1f)
                                setTextIsSelectable(true)
                                setPadding(0, 0, 0, (40 * resources.displayMetrics.density).toInt())
                                customSelectionActionModeCallback = object : ActionMode.Callback {
                                    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                                        menu.add(0, ENGLISH_STUDY_ACTION, 0, "问 AI").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                                        menu.add(0, ENGLISH_STUDY_ACTION + 1, 1, "做笔记")
                                        menu.add(0, ENGLISH_STUDY_ACTION + 2, 2, "朗读")
                                        menu.add(0, ENGLISH_STUDY_ACTION + 3, 3, "选句")
                                        menu.add(0, ENGLISH_STUDY_ACTION + 4, 4, "选段")
                                        menu.add(0, ENGLISH_STUDY_ACTION + 5, 1, R.string.study_dictionary_find)
                                        return true
                                    }
                                    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                                    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                                        if (item.itemId !in ENGLISH_STUDY_ACTION..ENGLISH_STUDY_ACTION + 5) return false
                                        if (item.itemId == ENGLISH_STUDY_ACTION + 5) {
                                            val quote = passage.selection
                                            if (quote.isNotBlank()) {
                                                dictionarySelection = source(quote) to passage
                                                assistantOpen = false
                                                notesOpen = false
                                            }
                                            mode.finish()
                                            return true
                                        }
                                        if (item.itemId >= ENGLISH_STUDY_ACTION + 3) {
                                            val value = text
                                            val range = expandStudyText(value.toString(), minOf(selectionStart, selectionEnd),
                                                maxOf(selectionStart, selectionEnd), item.itemId == ENGLISH_STUDY_ACTION + 4)
                                            if (value is android.text.Spannable && !range.isEmpty()) {
                                                android.text.Selection.setSelection(value, range.first, range.last + 1)
                                            }
                                            return true
                                        }
                                        mode.finish()
                                        if (passage.selection.isNotBlank()) when (item.itemId) {
                                            ENGLISH_STUDY_ACTION -> {
                                                assistantOpen = true
                                                notesOpen = false
                                                dictionarySelection = null
                                            }
                                            ENGLISH_STUDY_ACTION + 1 -> saveConfirm = true
                                            ENGLISH_STUDY_ACTION + 2 -> readAloud()
                                        }
                                        return true
                                    }
                                    override fun onDestroyActionMode(mode: ActionMode) = Unit
                                }
                            }
                        },
                        update = { view ->
                            val content = partText
                            if (view.text.toString() != content || view.text !is Spannable) {
                                view.text = SpannableString(content)
                            }
                            view.setTextColor(readerTextColor)
                            (view.text as? Spannable)?.let { text ->
                                val start = ((citationRange?.first ?: partStart) - partStart).coerceIn(0, content.length)
                                val end = ((citationRange?.last?.plus(1) ?: partStart) - partStart).coerceIn(0, content.length)
                                if (start < end) {
                                    if (text.getSpanStart(citationHighlight) != start || text.getSpanEnd(citationHighlight) != end) {
                                        text.setSpan(citationHighlight, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    }
                                } else if (text.getSpanStart(citationHighlight) >= 0) {
                                    text.removeSpan(citationHighlight)
                                }
                            }
                            if (jump >= 0 && content.isNotEmpty()) {
                                view.post {
                                    if (jump >= 0) view.layout?.let { layout ->
                                        val line = layout.getLineForOffset((jump - partStart).coerceIn(0, content.length))
                                        jump = -1
                                        scope.launch { scroll.scrollTo(if (line == 0) 0 else readerPadding + layout.getLineTop(line)) }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                    )
                    }
                    AnimatedVisibility(selection.isNotBlank()) {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(selection, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                                Row {
                                    TextButton(onClick = { expandSelection(false) }) { Text("选句") }
                                    TextButton(onClick = { expandSelection(true) }) { Text("选段") }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        assistantOpen = true
                                        notesOpen = false
                                        dictionarySelection = null
                                    }) {
                                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("问 AI")
                                    }
                                    if (dictionaryStudyTerm(selection) != null) {
                                        TextButton(onClick = {
                                            dictionarySelection = source(selection) to passage
                                            assistantOpen = false
                                            notesOpen = false
                                        }) {
                                            Text(stringResource(R.string.study_dictionary_find))
                                        }
                                    }
                                    TextButton(onClick = { saveConfirm = true }) {
                                        Icon(Icons.Default.BookmarkAdd, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("做笔记")
                                    }
                                    Box {
                                        IconButton(onClick = { selectionActionsOpen = true }) {
                                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.study_reader_more_actions))
                                        }
                                        DropdownMenu(
                                            expanded = selectionActionsOpen,
                                            onDismissRequest = { selectionActionsOpen = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.study_reader_read_selection)) },
                                                onClick = { selectionActionsOpen = false; readAloud() },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.study_reader_clear_selection)) },
                                                onClick = { selectionActionsOpen = false; passage = EnglishPassage("") },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                  }
                  if (wide && notesOpen && !assistantOpen) Column(Modifier.width(320.dp).padding(16.dp)) {
                      StudyNotesPanel(library.notes(material)) { openStudyDocument(context, it.uri) }
                  }
                  if (wide && assistantOpen) Column(Modifier.width(360.dp).fillMaxHeight().padding(12.dp)) {
                      EnglishStudySheet(selection, { assistantOpen = false }, { quote, answer ->
                          saveNote(quote, answer)
                        }, passage, library.session(source(selection)), inline = true,
                            searchDocument = ::searchDocument,
                            sourceAnswerScope = "document:$material",
                            contextLabel = document?.title ?: name,
                            contextLocation = if (sourceOffset >= 0) "正文位置 ${sourceOffset}" else "",
                            onOpenListening = { listening = true },
                            vocabularySource = source(selection).takeIf { sourceOffset >= 0 && selection.isNotBlank() },
                            onOpenExcerpt = ::openExcerpt)
                  }
                  if (wide) dictionarySelection?.let { (selected, selectedPassage) ->
                      Column(Modifier.width(432.dp)) {
                          com.xnotes.english.EnglishDictionaryDialog(
                              dictionaryStudyTerm(selected.quote).orEmpty(),
                              selected.quote,
                              selected,
                              onDismiss = { dictionarySelection = null },
                              passage = selectedPassage,
                              inlineWide = true,
                              onSave = { entry, quote ->
                                  openEnglishNote(context, document?.title ?: name, quote, entry.noteMarkdown(),
                                      linkedSource = selected.takeIf { quote.isNotBlank() })
                              },
                          )
                      }
                  }
                }
            }
        }
    }

    if (notesOpen && !assistantOpen && !wide) ModalBottomSheet(onDismissRequest = { notesOpen = false }) {
        StudyNotesPanel(library.notes(material)) { openStudyDocument(context, it.uri) }
    }
    if (listening) EnglishListeningDialog(selection) { listening = false }
    if (chapterPicker) AlertDialog(
        onDismissRequest = { chapterPicker = false },
        title = { Text("目录") },
        text = {
            LazyColumn(Modifier.height(320.dp)) {
                items(document?.sections.orEmpty().indices.toList()) { index ->
                    val sections = document?.sections.orEmpty()
                    TextButton(onClick = {
                        document?.chapterOffsets?.getOrNull(index)?.let(::goTo)
                        chapterPicker = false
                    }) { Text(sections[index].title) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { chapterPicker = false }) { Text("关闭") } },
    )
    if (assistantOpen && !wide) EnglishStudySheet(
        passageText = selection,
        searchDocument = ::searchDocument,
        sourceAnswerScope = "document:$material",
        contextLabel = document?.title ?: name,
        contextLocation = if (sourceOffset >= 0) "正文位置 ${sourceOffset}" else "",
        onOpenListening = { listening = true },
        vocabularySource = source(selection).takeIf { sourceOffset >= 0 && selection.isNotBlank() },
        onOpenExcerpt = ::openExcerpt,
        passage = passage,
        session = library.session(source(selection)),
        onDismiss = { assistantOpen = false },
        onSaveAnswer = { quotedText, answer ->
            saveNote(quotedText, answer)
            assistantOpen = false
        },
    )

    if (!wide) dictionarySelection?.let { (selected, selectedPassage) ->
        EnglishDictionaryDialog(dictionaryStudyTerm(selected.quote).orEmpty(), selected.quote, selected,
            onDismiss = { dictionarySelection = null },
            passage = selectedPassage,
            onSave = { entry, quote ->
                openEnglishNote(context, document?.title ?: name, quote, entry.noteMarkdown(),
                    linkedSource = selected.takeIf { quote.isNotBlank() })
            },
        )
    }

    if (saveConfirm) AlertDialog(
        onDismissRequest = { saveConfirm = false },
        title = { Text("保存到 XNotes") },
        text = { Text("选中的原文会创建为一条可编辑笔记。") },
        confirmButton = {
            TextButton(onClick = {
                saveNote(selection, "")
                saveConfirm = false
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = { saveConfirm = false }) { Text("取消") } },
    )
}

@Composable
internal fun StudyNotesPanel(notes: List<StudyNote>, onOpen: (StudyNote) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        Text("本篇笔记", style = MaterialTheme.typography.titleMedium)
        if (notes.isEmpty()) Text("暂无笔记", Modifier.padding(vertical = 12.dp))
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            items(notes, key = { it.id }) { note ->
                TextButton(onClick = { onOpen(note) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(Paths.stem(note.uri), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(note.quote, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

internal fun openEnglishNote(
    context: Context,
    title: String,
    passage: String,
    answer: String,
    linkedSource: StudySource? = null,
) {
    val noteId = java.util.UUID.randomUUID().toString()
    val library = EnglishLibrary(context)
    if (linkedSource != null) {
        library.add(noteId, library.material(linkedSource.uri), "", linkedSource.range, linkedSource.quote)
    }
    val folder = File(context.cacheDir, "english-notes").apply { mkdirs() }
    val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000
    folder.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
    val target = java.nio.file.Files.createTempDirectory(folder.toPath(), "note-").toFile()
    val heading = com.xnotes.core.util.DocumentKind.stripSuffix(title).replace(Regex("[\\r\\n]+"), " ")
    val file = File(target, "${Paths.baseName(heading).take(80).ifBlank { "English study" }} - 学习笔记.md")
    val markdown = buildString {
        appendLine("# $heading")
        if (linkedSource != null && passage.isNotBlank()) {
            val link = Uri.parse("xnotes-source://material").buildUpon()
                .appendQueryParameter("id", noteId).build()
            appendLine()
            appendLine("[返回原文]($link)")
        }
        if (passage.isNotBlank()) {
            appendLine()
            appendLine("> ${passage.replace("\n", "\n> ")}")
        }
        if (answer.isNotBlank()) {
            appendLine()
            appendLine(answer)
        }
    }
    file.writeText(markdown, Charsets.UTF_8)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(context, EditorActivity::class.java).apply {
        action = "${context.packageName}.STUDY"
        data = uri
        putExtra("createStudyNote", noteId)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}

internal fun openEnglishSource(context: Context, target: String): Boolean {
    val link = Uri.parse(target)
    if (link.scheme != "xnotes-source" || link.authority != "material") return false
    val indexed = link.getQueryParameter("id")?.let { EnglishLibrary(context).source(it) }
    val source = (indexed?.uri ?: link.getQueryParameter("uri"))?.let(Uri::parse) ?: return false
    val offset = indexed?.range?.start ?: link.getQueryParameter("offset")?.toIntOrNull()?.takeIf { it >= 0 } ?: return false
    if (source.scheme != "content" || !DocumentsContract.isTreeUri(source)) return false
    if (source.authority == "${context.packageName}.documents") {
        // The internal provider is deliberately absent from the system document picker.
        val id = runCatching { DocumentsContract.getDocumentId(source) }.getOrNull() ?: return false
        if (!id.startsWith("root/") || id.removePrefix("root/").split('/').any {
                it.isEmpty() || it == "." || it == ".." || '\\' in it
            }) return false
    } else if (!DocumentsContract.isDocumentUri(context, source)) {
        return false
    }
    val name = runCatching {
        context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: return false
    val kind = com.xnotes.core.util.DocumentKind.ofName(name)
    if (indexed != null && (kind == com.xnotes.core.util.DocumentKind.PDF || kind == com.xnotes.core.util.DocumentKind.NOTE)) {
        openStudyDocument(context, source.toString(), indexed.range, indexed.quote.takeIf(String::isNotBlank))
        return true
    }
    if (kind?.isEnglishMaterial != true) return false
    openStudyDocument(context, source.toString(), StudyRange(0, offset, 0, offset),
        indexed?.quote?.takeIf(String::isNotBlank))
    return true
}

internal fun openStudyDocument(context: Context, uri: String, range: StudyRange? = null, quote: String? = null) {
    val source = Uri.parse(uri)
    if (range != null) {
        val name = runCatching {
            context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        if (name != null && com.xnotes.core.util.DocumentKind.ofName(name)?.isEnglishMaterial == true) {
            context.startActivity(Intent(context, EnglishReaderActivity::class.java)
                .setData(source).putExtra(EXTRA_SOURCE_OFFSET, range.start)
                .putExtra(EXTRA_SOURCE_QUOTE, quote)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
    }
    context.startActivity(Intent(context, EditorActivity::class.java).apply {
        action = "${context.packageName}.STUDY"
        data = source
        range?.let { putExtra("studyRange", intArrayOf(it.startPage, it.start, it.endPage, it.end)) }
        quote?.let { putExtra("studyQuote", it) }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    })
}

internal fun loadEnglishDocument(context: Context, uri: Uri, name: String): EnglishDocument {
    val extension = name.substringAfterLast('.', "").lowercase()
    require(extension in setOf("epub", "txt")) { "请选择 EPUB 或 TXT 文件" }
    val temp = File.createTempFile("english-reader-", ".$extension", context.cacheDir)
    return try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { output -> copyEnglishMaterial(input, output, extension) }
        } ?: error("无法打开资料")
        if (extension == "txt") {
            val text = temp.readText(Charsets.UTF_8).removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
            require(text.isNotBlank()) { "TXT 文件没有正文" }
            EnglishDocument(name.substringBeforeLast('.'), listOf(EnglishSection("", text)))
        } else readEpub(temp, name.substringBeforeLast('.'))
    } finally {
        temp.delete()
    }
}

internal fun copyEnglishMaterial(input: InputStream, output: OutputStream, extension: String) {
    val maxBytes = if (extension == "txt") 10L * 1024 * 1024 else 80L * 1024 * 1024
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= maxBytes) { "${extension.uppercase()} 文件超过大小限制" }
        output.write(buffer, 0, count)
    }
}

private fun readEpub(file: File, fallbackTitle: String): EnglishDocument = ZipFile(file).use { zip ->
    fun entry(name: String, limit: Int = 8 * 1024 * 1024): String {
        val record = zip.getEntry(name) ?: error("EPUB 缺少文件：$name")
        return zip.getInputStream(record).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= limit) { "EPUB 章节超过大小限制" }
                output.write(buffer, 0, count)
            }
            output.toString("UTF-8")
        }
    }

    fun xml(value: String) = Jsoup.parse(value, "", Parser.xmlParser())

    val container = xml(entry("META-INF/container.xml"))
    val packagePath = container.selectFirst("rootfile")?.attr("full-path")?.takeIf(String::isNotBlank)
        ?: error("EPUB 缺少 OPF 目录")
    val packageDocument = xml(entry(packagePath))
    val base = packagePath.substringBeforeLast('/', "")
    val hrefById = packageDocument.select("manifest > item").associate { it.attr("id") to it.attr("href") }
    val spine = packageDocument.select("spine > itemref")
    require(spine.size <= 2000) { "EPUB 章节数量超过限制" }
    val sections = mutableListOf<EnglishSection>()
    var total = 0
    for (item in spine) {
        if (item.attr("linear") == "no") continue
        val href = hrefById[item.attr("idref")] ?: continue
        val normalized = URI("${base.trimEnd('/')}/").resolve(href.substringBefore('#')).normalize().path
            .removePrefix("/")
        require(!normalized.startsWith("../")) { "EPUB 目录路径无效" }
        val chapter = Jsoup.parse(entry(normalized))
        val chapterTitle = chapter.title().takeIf(String::isNotBlank)
            ?: chapter.selectFirst("h1, h2, h3")?.text()?.takeIf(String::isNotBlank)
            ?: "第 ${sections.size + 1} 章"
        chapter.select("script, style, svg, nav").remove()
        val body = chapter.body().html()
        val text = htmlText(body).lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString("\n\n")
        if (text.isNotBlank()) {
            total += text.length
            require(total <= 2_000_000) { "EPUB 正文超过大小限制" }
            sections += EnglishSection(chapterTitle, text)
        }
    }
    require(sections.isNotEmpty()) { "EPUB 没有可读取的正文" }
    EnglishDocument(fallbackTitle, sections)
}

private fun htmlText(value: String): String = Html.fromHtml(
    value, Html.FROM_HTML_MODE_COMPACT,
).toString().replace('\u00a0', ' ').trim()
