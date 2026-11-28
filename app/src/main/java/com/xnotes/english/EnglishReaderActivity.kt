package com.xnotes.english

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.speech.tts.TextToSpeech
import android.text.Html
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class EnglishSection(val title: String, val text: String)

data class EnglishDocument(val title: String, val sections: List<EnglishSection>) {
    val text = sections.joinToString("\n\n") { section ->
        if (section.title.isBlank()) section.text else "${section.title}\n\n${section.text}"
    }
}

private const val ENGLISH_STUDY_ACTION = 0x584e
internal const val ENGLISH_SOURCE_SCHEME = "xnotes-source:"
private const val EXTRA_SOURCE_OFFSET = "english_source_offset"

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
                EnglishReaderScreen(uri, name, intent.getIntExtra(EXTRA_SOURCE_OFFSET, -1), onClose = ::finish)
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
private fun EnglishReaderScreen(uri: Uri, name: String, initialOffset: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val readerPadding = with(LocalDensity.current) { 28.dp.roundToPx() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var speech by remember { mutableStateOf<TextToSpeech?>(null) }
    var speechReady by remember { mutableStateOf(false) }
    val readerTextColor = MaterialTheme.colorScheme.onSurface.toArgb()
    var loading by remember(uri) { mutableStateOf(true) }
    var document by remember(uri) { mutableStateOf<EnglishDocument?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var passage by remember(uri) { mutableStateOf(EnglishPassage("")) }
    var sourceOffset by remember(uri) { mutableStateOf(-1) }
    var positioned by remember(uri) { mutableStateOf(initialOffset < 0) }
    val selection = passage.selection
    var assistantOpen by remember(uri) { mutableStateOf(false) }
    var saveConfirm by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        speech = TextToSpeech(context) { status ->
            scope.launch {
                speechReady = status == TextToSpeech.SUCCESS &&
                    (speech?.setLanguage(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
            }
        }
        onDispose {
            speech?.shutdown()
            speech = null
        }
    }

    val readAloud: () -> Unit = {
        val text = passage.selection
        val engine = speech
        val limit = TextToSpeech.getMaxSpeechInputLength()
        val error = when {
            !speechReady || engine == null -> "英语语音不可用，请检查系统文字转语音设置。"
            text.length > limit -> "单次朗读最多支持 ${limit} 个字符，请缩短选区。"
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "english-selection") != TextToSpeech.SUCCESS -> "无法朗读选文。"
            else -> null
        }
        if (error != null) scope.launch { snackbar.showSnackbar(error) }
    }

    LaunchedEffect(uri) {
        loading = true
        try {
            val value = withContext(Dispatchers.IO) { loadEnglishDocument(context, uri, name) }
            document = value
            error = null
        } catch (failure: Exception) {
            error = failure.message ?: "无法读取英语资料"
        } finally {
            loading = false
        }
    }

    BackHandler(assistantOpen) { assistantOpen = false }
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
                    IconButton(onClick = { assistantOpen = true }) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "AI 助手")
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
                document != null -> Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${document!!.text.length} 个字符 · 长按并拖动选择词句、句子或段落",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                    AndroidView(
                        factory = { viewContext ->
                            object : TextView(viewContext) {
                                override fun onSelectionChanged(selStart: Int, selEnd: Int) {
                                    super.onSelectionChanged(selStart, selEnd)
                                    val content = text ?: return
                                    val start = minOf(selStart, selEnd)
                                    val end = maxOf(selStart, selEnd)
                                    if (start < 0 || end > content.length || start == end) return
                                    sourceOffset = start
                                    passage = EnglishPassage(
                                        content.subSequence(start, end).toString().trim(),
                                        content.subSequence((start - 800).coerceAtLeast(0), start).toString(),
                                        content.subSequence(end, (end + 800).coerceAtMost(content.length)).toString(),
                                    )
                                }
                            }.apply {
                                textSize = 21f
                                typeface = Typeface.SERIF
                                setTextColor(readerTextColor)
                                setLineSpacing(11f, 1f)
                                setTextIsSelectable(true)
                                setPadding(0, 0, 0, (40 * resources.displayMetrics.density).toInt())
                                customSelectionActionModeCallback = object : ActionMode.Callback {
                                    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                                        menu.add(0, ENGLISH_STUDY_ACTION, 0, "AI 学习")
                                        menu.add(0, ENGLISH_STUDY_ACTION + 1, 1, "选文笔记")
                                        menu.add(0, ENGLISH_STUDY_ACTION + 2, 2, "朗读")
                                        return true
                                    }
                                    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                                    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                                        if (item.itemId !in ENGLISH_STUDY_ACTION..ENGLISH_STUDY_ACTION + 2) return false
                                        mode.finish()
                                        if (passage.selection.isNotBlank()) when (item.itemId) {
                                            ENGLISH_STUDY_ACTION -> assistantOpen = true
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
                            val content = document?.text.orEmpty()
                            if (view.text.toString() != content) view.text = content
                            view.setTextColor(readerTextColor)
                            if (!positioned && content.isNotEmpty()) {
                                view.post {
                                    if (!positioned) view.layout?.let { layout ->
                                        positioned = true
                                        val line = layout.getLineForOffset(initialOffset.coerceIn(0, content.length))
                                        scope.launch { scroll.scrollTo(readerPadding + layout.getLineTop(line)) }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .verticalScroll(scroll)
                            .padding(horizontal = 42.dp, vertical = 28.dp),
                    )
                    AnimatedVisibility(selection.isNotBlank()) {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(selection, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { assistantOpen = true }) {
                                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("AI 学习")
                                    }
                                    TextButton(onClick = { saveConfirm = true }) {
                                        Icon(Icons.Default.BookmarkAdd, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("保存选文")
                                    }
                                    TextButton(onClick = readAloud) { Text("朗读") }
                                    TextButton(onClick = { speech?.stop() }) { Text("停止") }
                                    IconButton(onClick = {
                                        passage = EnglishPassage("")
                                    }) { Icon(Icons.Default.Close, contentDescription = "清除选区") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (assistantOpen) EnglishStudySheet(
        passageText = selection,
        passage = passage,
        onDismiss = { assistantOpen = false },
        onSaveAnswer = { quotedText, answer ->
            openEnglishNote(context, document?.title ?: name, quotedText, answer, uri, sourceOffset)
            assistantOpen = false
        },
    )

    if (saveConfirm) AlertDialog(
        onDismissRequest = { saveConfirm = false },
        title = { Text("保存到 XNotes") },
        text = { Text("选中的原文会创建为一条可编辑笔记。") },
        confirmButton = {
            TextButton(onClick = {
                openEnglishNote(context, document?.title ?: name, selection, "", uri, sourceOffset)
                saveConfirm = false
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = { saveConfirm = false }) { Text("取消") } },
    )
}

internal fun openEnglishNote(
    context: Context,
    title: String,
    passage: String,
    answer: String,
    source: Uri? = null,
    offset: Int = -1,
) {
    val folder = File(context.cacheDir, "english-notes").apply { mkdirs() }
    val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000
    folder.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
    val target = java.nio.file.Files.createTempDirectory(folder.toPath(), "note-").toFile()
    val heading = com.xnotes.core.util.DocumentKind.stripSuffix(title).replace(Regex("[\\r\\n]+"), " ")
    val file = File(target, "${Paths.baseName(heading).take(80).ifBlank { "English study" }} - 学习笔记.md")
    val markdown = buildString {
        appendLine("# $heading")
        if (source != null && offset >= 0 && passage.isNotBlank()) {
            val link = Uri.parse("xnotes-source://material").buildUpon()
                .appendQueryParameter("uri", source.toString())
                .appendQueryParameter("offset", offset.toString()).build()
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
        action = Intent.ACTION_VIEW
        setDataAndType(uri, "text/markdown")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}

internal fun openEnglishSource(context: Context, target: String): Boolean {
    val link = Uri.parse(target)
    if (link.scheme != "xnotes-source" || link.authority != "material") return false
    val source = link.getQueryParameter("uri")?.let(Uri::parse) ?: return false
    val offset = link.getQueryParameter("offset")?.toIntOrNull()?.takeIf { it >= 0 } ?: return false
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
    if (com.xnotes.core.util.DocumentKind.ofName(name)?.isEnglishMaterial != true) return false
    context.startActivity(Intent(context, EnglishReaderActivity::class.java)
        .setData(source).putExtra(EXTRA_SOURCE_OFFSET, offset)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    return true
}

private suspend fun loadEnglishDocument(context: Context, uri: Uri, name: String): EnglishDocument =
    withContext(Dispatchers.IO) {
        val extension = name.substringAfterLast('.', "").lowercase()
        require(extension in setOf("epub", "txt")) { "请选择 EPUB 或 TXT 文件" }
        val temp = File.createTempFile("english-reader-", ".$extension", context.cacheDir)
        try {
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
