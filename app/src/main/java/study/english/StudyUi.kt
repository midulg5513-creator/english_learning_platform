package study.english

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private val ImportTypes = arrayOf("application/pdf", "application/epub+zip", "text/plain", "application/octet-stream")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyApp(model: StudyModel) {
    val materials by model.library.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var settings by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val material = model.material
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::import) }
    val restorer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::restore) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        uri?.let { model.export(it, "pdf") }
    }
    val markdown = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        uri?.let { model.export(it, "md") }
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { model.export(it, "zip") }
    }
    LaunchedEffect(model.message) {
        if (model.message.isNotBlank()) {
            val text = model.message
            snackbar.showSnackbar(text)
            if (model.message == text) model.message = ""
        }
    }
    BackHandler(material != null) { model.close() }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(
            title = { Text(material?.title ?: "英语研读", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                if (material != null) IconButton(onClick = model::close) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回资料库")
                }
            },
            actions = {
                if (material == null) IconButton(onClick = { settings = true }) { Icon(Icons.Default.Settings, "AI 设置") }
                Box {
                    IconButton(onClick = { menu = true }, enabled = !model.busy) { Icon(Icons.Default.MoreVert, "更多") }
                    DropdownMenu(menu, { menu = false }) {
                        if (material?.format == "pdf") DropdownMenuItem({ Text("导出带批注的 PDF") }, {
                            menu = false; pdf.launch("${material.title} - 批注.pdf")
                        })
                        if (material != null) DropdownMenuItem({ Text("导出 Markdown 笔记") }, {
                            menu = false; markdown.launch("${material.title} - 笔记.md")
                        })
                        DropdownMenuItem({ Text("备份资料库") }, { menu = false; backup.launch("英语研读.zip") })
                        if (material == null) DropdownMenuItem({ Text("导入备份") }, {
                            menu = false; restorer.launch(arrayOf("application/zip", "application/octet-stream"))
                        })
                        if (material != null) DropdownMenuItem({ Text("AI 设置") }, { menu = false; settings = true })
                    }
                }
            }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (material == null) LibraryPanel(materials, model.busy, model::open) { importer.launch(ImportTypes) }
            else ReaderPanel(model, material)
        }
    }
    if (settings) SettingsDialog(model) { settings = false }
}

@Composable
private fun LibraryPanel(materials: List<Material>, busy: Boolean, open: (Material) -> Unit, import: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1000.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("资料库", style = MaterialTheme.typography.headlineLarge)
                    Text("${materials.size} 份学习资料", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(import, enabled = !busy) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("导入资料")
                }
            }
            Spacer(Modifier.height(24.dp))
            if (materials.isEmpty()) {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.MenuBook, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("从一份英语资料开始", style = MaterialTheme.typography.titleLarge)
                        Text("导入 PDF、EPUB 或 TXT，选中词句查看解释、朗读和记笔记。")
                    }
                }
            } else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(materials, key = { it.id }) { item ->
                    OutlinedCard(onClick = { open(item) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                Text("${item.format.uppercase()}  ·  ${locationLabel(item, item.section)}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        }
    }
}

private fun locationLabel(item: Material, section: Int) =
    if (item.format == "pdf") "第 ${section + 1} 页" else "第 ${section + 1} 节"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderPanel(model: StudyModel, material: Material) {
    val isPdf = material.format == "pdf"
    var tool by rememberSaveable(material.id) { mutableStateOf(PaperTool.Select) }
    var finger by rememberSaveable(material.id) { mutableStateOf(false) }
    var size by rememberSaveable(material.id) { mutableFloatStateOf(21f) }
    var sheet by rememberSaveable(material.id) { mutableStateOf(false) }
    var editor by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Annotation?>(null) }
    var anchor by remember { mutableStateOf<Anchor?>(null) }
    var jumpPicker by remember { mutableStateOf(false) }
    val selected = model.selection
    fun edit(kind: String, position: Anchor?, existing: Annotation? = null) {
        editor = kind; editing = existing; anchor = position
    }
    var focusRequest by remember { mutableIntStateOf(0) }
    var focusTarget by remember { mutableStateOf<Anchor?>(null) }
    val notesPanel: @Composable () -> Unit = {
        NotesPanel(model, material, onEdit = { edit(it.kind, Anchor.decode(it.anchor), it) },
            onNew = { kind -> edit(kind, selected ?: model.pageAnchor()) },
            onJump = { position ->
                sheet = false
                focusRequest++
                focusTarget = position
                model.jump(position.section, position)
            })
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isPdf) {
                for ((mode, label) in listOf(PaperTool.Select to "选词", PaperTool.Pen to "笔",
                    PaperTool.Marker to "荧光笔", PaperTool.Erase to "橡皮")) {
                    FilterChip(tool == mode, { tool = mode }, { Text(label) })
                }
                FilterChip(finger, { finger = !finger }, { Text("手指书写") })
            } else {
                OutlinedButton({ size = (size - 2).coerceAtLeast(15f) }) { Text("A−") }
                OutlinedButton({ size = (size + 2).coerceAtMost(37f) }) { Text("A+") }
            }
            IconButton(model::undo, enabled = model.undoAvailable) { Icon(Icons.Default.Undo, "撤销") }
            IconButton(model::redo, enabled = model.redoAvailable) { Icon(Icons.Default.Redo, "重做") }
            TextButton({ edit("note", model.pageAnchor()) }) { Text("写批注") }
            TextButton({ sheet = true }) { Text("学习笔记") }
        }
        HorizontalDivider()
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 850.dp
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFE9EDED))) {
                    val page = model.page
                    if (model.pages == 0 || isPdf && page == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else if (page != null) {
                        val pageNotes = remember(model.notes, model.section) {
                            model.notes.map { it to Anchor.decode(it.anchor) }.filter { it.second.section == model.section }
                        }
                        val inks = remember(pageNotes) { pageNotes.filter { it.first.kind == "ink" }.map { it.first.id to Ink.decode(it.first.body) } }
                        val highlights = pageNotes.flatMap { it.second.rects } + selected?.rects.orEmpty() +
                            model.activeSentence?.let { page.boxes(it.start, it.end) }.orEmpty()
                        AndroidView(factory = { PaperView(it) }, modifier = Modifier.fillMaxSize(), update = {
                            it.page = page
                            it.tool = tool
                            it.fingerInk = finger
                            it.inks = inks
                            it.highlights = highlights
                            it.onInk = { ink -> model.note("ink", ink.encode(), model.pageAnchor()) }
                            it.onErase = model::erase
                            it.onSelection = { from, to ->
                                sheet = true
                                model.select(from, to)
                            }
                            focusTarget?.takeIf { target -> target == selected }?.let { target ->
                                it.reveal(focusRequest, target.rects.firstOrNull())
                            }
                            it.invalidate()
                        })
                        if (page.text.isBlank()) {
                            Surface(Modifier.align(Alignment.TopCenter).padding(8.dp), shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text("本页没有可选文字", style = MaterialTheme.typography.bodySmall)
                                    TextButton({ edit("manual", model.pageAnchor()) }) { Text("粘贴或输入词句") }
                                }
                            }
                        }
                    } else TextPage(model, size, focusRequest, focusTarget) {
                        sheet = true
                        model.select(it)
                    }
                }
                if (wide) {
                    VerticalDivider()
                    Surface(Modifier.width(345.dp).fillMaxHeight()) { notesPanel() }
                } else if (sheet) {
                    ModalBottomSheet(onDismissRequest = { sheet = false }) {
                        Box(Modifier.fillMaxWidth().heightIn(max = 520.dp)) { notesPanel() }
                    }
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            IconButton({ model.jump(model.section - 1) }, enabled = model.section > 0) { Icon(Icons.Default.ChevronLeft, "上一页或上一节") }
            TextButton({ jumpPicker = true }, enabled = model.pages > 0) {
                Text("${locationLabel(material, model.section)} / ${model.pages}")
            }
            IconButton({ model.jump(model.section + 1) }, enabled = model.section + 1 < model.pages) {
                Icon(Icons.Default.ChevronRight, "下一页或下一节")
            }
            IconButton({ model.speechMove(-1) }, enabled = model.text.isNotBlank()) { Icon(Icons.Default.SkipPrevious, "上一句") }
            IconButton(model::toggleSpeech, enabled = model.playing || model.text.isNotBlank()) {
                Icon(if (model.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (model.playing) "暂停" else "朗读")
            }
            IconButton({ model.speechMove(1) }, enabled = model.text.isNotBlank()) { Icon(Icons.Default.SkipNext, "下一句") }
            FilterChip(model.loop, { model.loop = !model.loop }, { Text("单句循环") })
            TextButton({ model.speed = when (model.speed) { .75f -> 1f; 1f -> 1.25f; 1.25f -> 1.5f; else -> .75f } }) {
                Text("${model.speed}×")
            }
        }
    }
    if (jumpPicker) {
        var number by remember { mutableStateOf((model.section + 1).toString()) }
        AlertDialog(onDismissRequest = { jumpPicker = false }, title = { Text("跳到原文") },
            text = {
                if (!isPdf) LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(model.chapters.size) { i ->
                        TextButton({ model.jump(i); jumpPicker = false }) { Text(model.chapters[i].title, maxLines = 2) }
                    }
                } else OutlinedTextField(number, { number = it.filter(Char::isDigit) }, label = { Text("页码") }, singleLine = true)
            }, confirmButton = {
                if (isPdf) TextButton({ model.jump((number.toIntOrNull() ?: 1) - 1); jumpPicker = false },
                    enabled = (number.toIntOrNull() ?: 0) in 1..model.pages) { Text("跳转") }
            }, dismissButton = { TextButton({ jumpPicker = false }) { Text("关闭") } })
    }
    when (val kind = editor) {
        null -> Unit
        "phrase" -> PhraseEditor(model, { editor = null })
        "card" -> CardEditor(editing?.body, { editor = null }) {
            model.note("card", it, anchor ?: model.pageAnchor(), editing)
            editor = null
        }
        else -> NoteEditor(if (kind == "manual") "输入本页词句" else label(kind), editing?.body.orEmpty(),
            { editor = null }) {
            if (kind == "manual") {
                sheet = true
                model.manual(it)
            } else model.note(kind, it, anchor ?: model.pageAnchor(), editing)
            editor = null
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun TextPage(model: StudyModel, size: Float, focusRequest: Int, focusTarget: Anchor?, select: (Int) -> Unit) {
    val source = model.text
    val scroll = key(model.section) { rememberScrollState() }
    var layout by remember(source) { mutableStateOf<TextLayoutResult?>(null) }
    var headerHeight by remember(source) { mutableIntStateOf(0) }
    val topPadding = with(LocalDensity.current) { 26.dp.roundToPx() }
    val ranges = remember(model.notes, model.section) {
        model.notes.map { Anchor.decode(it.anchor) }.filter { it.section == model.section }
    }
    val selected = model.selection
    val active = model.activeSentence
    val annotated = remember(source, ranges, selected, active) {
        buildAnnotatedString {
            append(source)
            ranges.forEach { if (it.start in 0 until it.end && it.end <= length)
                addStyle(SpanStyle(background = Color(0xFFE7EED6)), it.start, it.end)
            }
            if (selected != null && selected.start in 0 until selected.end && selected.end <= length)
                addStyle(SpanStyle(background = Color(0xFFFFE594)), selected.start, selected.end)
            if (active != null && active.start in 0 until active.end && active.end <= length)
                addStyle(SpanStyle(background = Color(0xFFC7EBDD)), active.start, active.end)
        }
    }
    LaunchedEffect(layout, headerHeight, active?.start, focusRequest, selected == focusTarget) {
        val offset = active?.start ?: focusTarget?.takeIf { it == selected }?.start
        if (offset != null && offset in source.indices) layout?.let { result ->
            val y = topPadding + headerHeight + result.getLineTop(result.getLineForOffset(offset)).toInt()
            if (y !in scroll.value..(scroll.value + scroll.viewportSize - 100)) {
                scroll.scrollTo((y - topPadding).coerceAtLeast(0))
            }
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).verticalScroll(scroll).padding(26.dp)) {
        Column(Modifier.onSizeChanged { headerHeight = it.height }) {
            model.chapters.getOrNull(model.section)?.let { Text(it.title, style = MaterialTheme.typography.titleLarge) }
            Spacer(Modifier.height(18.dp))
        }
        val style = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Serif,
            fontSize = size.sp, lineHeight = (size * 1.55f).sp)
        ClickableText(annotated, style = style, onTextLayout = { layout = it }, onClick = select)
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun PhraseEditor(model: StudyModel, dismiss: () -> Unit) {
    val anchor = model.selection ?: return
    val source = model.text
    val sentence = remember(source, anchor) {
        sentences(source).firstOrNull { anchor.start in it.start until it.end }
    } ?: return
    var first by remember(anchor) { mutableIntStateOf(anchor.start) }
    var last by remember(anchor) { mutableIntStateOf((anchor.end - 1).coerceAtMost(sentence.end - 1)) }
    var nextStarts by remember(anchor) { mutableStateOf(true) }
    val styled = buildAnnotatedString {
        append(sentence.text)
        val start = wordAt(source, minOf(first, last))?.first ?: first
        val end = (wordAt(source, maxOf(first, last))?.last ?: last) + 1
        if (start >= sentence.start && end <= sentence.end) {
            addStyle(SpanStyle(background = Color(0xFFFFE594)), start - sentence.start, end - sentence.start)
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("选择短语") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (nextStarts) "轻点起始词" else "轻点结束词")
            @Suppress("DEPRECATION")
            ClickableText(styled, modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodyLarge, onClick = { index ->
                    val offset = sentence.start + index
                    if (wordAt(source, offset) != null) {
                        if (nextStarts) { first = offset; last = offset } else last = offset
                        nextStarts = !nextStarts
                    }
                })
        }
    }, confirmButton = { TextButton({ model.select(first, last); dismiss() }) { Text("使用选文") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}

@Composable
private fun NotesPanel(
    model: StudyModel, material: Material, onEdit: (Annotation) -> Unit, onNew: (String) -> Unit, onJump: (Anchor) -> Unit
) {
    val selection = model.selection
    val visible = if (model.showVocabulary) model.notes.filter { it.kind == "word" } else model.notes
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 14.dp)) {
        if (selection != null && selection.quote.isNotBlank()) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    SelectionContainer { Text(selection.quote, style = MaterialTheme.typography.titleMedium) }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        if (selection.start >= 0) TextButton(model::selectWholeSentence) { Text("选整句") }
                        if (selection.start >= 0) TextButton({ onNew("phrase") }) { Text("扩选词句") }
                        TextButton(model::speakSelection) { Text("朗读选文") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (kind in listOf("词汇", "短语", "句子")) OutlinedButton({ model.explain(kind) },
                            enabled = !model.lookupBusy, contentPadding = PaddingValues(horizontal = 9.dp)) { Text(kind) }
                    }
                    if (model.lookupBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    if (model.explanation.isNotBlank()) {
                        SelectionContainer { Text(model.explanation, Modifier.padding(top = 10.dp)) }
                        TextButton({ model.note("ai", model.explanation) }) { Text("保存解释") }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ model.note("word", model.explanation.ifBlank { selection.quote }) }) { Text("收藏词句") }
                        TextButton({ onNew("note") }) { Text("打字") }
                        TextButton({ onNew("card") }) { Text("手写") }
                        if (selection.start >= 0) TextButton({ model.note("highlight", selection.quote) }) { Text("高亮") }
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!model.showVocabulary, { model.showVocabulary = false }, { Text("全部笔记") })
                FilterChip(model.showVocabulary, { model.showVocabulary = true }, { Text("生词本") })
            }
            if (visible.isEmpty()) Text("选中原文可查询并保存笔记。", style = MaterialTheme.typography.bodySmall)
        }
        items(visible.asReversed(), key = { it.id }) { note ->
            val position = remember(note.anchor) { Anchor.decode(note.anchor) }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Text("${label(note.kind)}  ·  ${locationLabel(material, position.section)}",
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    if (position.quote.isNotBlank()) Text(position.quote, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (note.kind == "card") {
                        val inks = remember(note.body) { decodeCard(note.body) }
                        AndroidView(factory = { PaperView(it).apply { isEnabled = false } }, modifier = Modifier.fillMaxWidth().height(90.dp),
                            update = { view -> view.inks = inks.mapIndexed { index, ink -> index.toString() to ink }; view.invalidate() })
                    } else if (note.kind !in setOf("ink", "highlight")) {
                        Text(note.body, maxLines = 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    Row {
                        TextButton({ onJump(position) }) { Text("回到原文") }
                        if (note.kind in setOf("note", "card", "ai", "word")) TextButton({ onEdit(note) }) { Text("查看或编辑") }
                        TextButton({ model.erase(setOf(note.id)) }) { Text("删除") }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteEditor(title: String, initial: String, dismiss: () -> Unit, save: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 9,
            label = { Text("文字") })
    }, confirmButton = { TextButton({ save(text.trim()) }, enabled = text.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}

@Composable
private fun CardEditor(initial: String?, dismiss: () -> Unit, save: (String) -> Unit) {
    var inks by remember(initial) { mutableStateOf(initial?.let(::decodeCard).orEmpty()) }
    var tool by remember { mutableStateOf(PaperTool.Pen) }
    var finger by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("手写卡片") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(tool == PaperTool.Pen, { tool = PaperTool.Pen }, { Text("笔") })
                FilterChip(tool == PaperTool.Erase, { tool = PaperTool.Erase }, { Text("橡皮") })
                FilterChip(finger, { finger = !finger }, { Text("手指") })
            }
            AndroidView(factory = { PaperView(it) }, modifier = Modifier.fillMaxWidth().aspectRatio(1.65f),
                update = { view ->
                    view.tool = tool
                    view.fingerInk = finger
                    view.inks = inks.mapIndexed { index, ink -> index.toString() to ink }
                    view.onInk = { ink -> inks = inks + ink }
                    view.onErase = { ids -> inks = inks.filterIndexed { index, _ -> index.toString() !in ids } }
                    view.invalidate()
                })
        }
    }, confirmButton = { TextButton({ save(encodeCard(inks)) }, enabled = inks.isNotEmpty()) { Text("保存") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}

@Composable
private fun SettingsDialog(model: StudyModel, dismiss: () -> Unit) {
    var url by remember { mutableStateOf(model.config.url) }
    var name by remember { mutableStateOf(model.config.model) }
    var secret by remember { mutableStateOf(model.config.key) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("AI 设置") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("点 AI 查询时，选中文字和邻近文字会发送给你配置的服务。")
            OutlinedTextField(url, { url = it }, label = { Text("HTTPS API 地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it }, label = { Text("模型名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(secret, { secret = it }, label = { Text("API 密钥") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            TextButton({ model.saveConfig(AiSettings(url.trim(), name.trim(), secret.trim()), true) }, enabled = !model.busy) {
                Text(if (model.busy) "正在连接…" else "测试连接")
            }
        }
    }, confirmButton = { TextButton({
        val valid = url.isBlank() || runCatching { endpoint(url) }.isSuccess
        if (valid) { model.saveConfig(AiSettings(url, name, secret), false); dismiss() }
        else model.message = "请输入有效的 HTTPS API 地址"
    }, enabled = !model.busy) { Text("保存") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}
