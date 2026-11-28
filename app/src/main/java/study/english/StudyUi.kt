package study.english

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private val ImportTypes = arrayOf("application/pdf", "application/epub+zip", "text/plain", "application/octet-stream")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyApp(model: StudyModel) {
    val materials by model.library.collectAsState()
    val folders by model.folders.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var settings by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var libraryFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val material = model.material
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let { uri -> model.import(uri, libraryFolder) }
    }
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
            if (material == null) LibraryPanel(
                materials, folders, libraryFolder, model.busy, model,
                onSelectFolder = { libraryFolder = it },
                onImport = { importer.launch(ImportTypes) },
            )
            else ReaderPanel(model, material)
        }
    }
    if (settings) SettingsDialog(model) { settings = false }
}

@Composable
private fun LibraryPanel(
    materials: List<Material>,
    folders: List<StudyFolder>,
    selectedFolderId: String?,
    busy: Boolean,
    model: StudyModel,
    onSelectFolder: (String?) -> Unit,
    onImport: () -> Unit,
) {
    var createFolder by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<StudyFolder?>(null) }
    var deletingFolder by remember { mutableStateOf<StudyFolder?>(null) }
    var movingFolder by remember { mutableStateOf<StudyFolder?>(null) }
    var editingMaterial by remember { mutableStateOf<Material?>(null) }
    var deletingMaterial by remember { mutableStateOf<Material?>(null) }
    var movingMaterial by remember { mutableStateOf<Material?>(null) }
    val current = folders.firstOrNull { it.id == selectedFolderId }
    val visibleFolders = folders.filter { it.parentId == selectedFolderId }
    val visibleMaterials = materials.filter { it.folderId == selectedFolderId }
    val breadcrumbs = folderPath(folders, selectedFolderId)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1000.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(current?.name ?: "资料库", style = MaterialTheme.typography.headlineLarge)
                    Text("${materials.size} 份学习资料", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ createFolder = true }, enabled = !busy) {
                        Icon(Icons.Default.CreateNewFolder, null)
                        Spacer(Modifier.width(8.dp))
                        Text("新建文件夹")
                    }
                    Button(onImport, enabled = !busy) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("导入资料")
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ onSelectFolder(null) }) { Text("全部资料") }
                breadcrumbs.forEach { folder ->
                    Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ onSelectFolder(folder.id) }) { Text(folder.name, maxLines = 1) }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (visibleFolders.isEmpty() && visibleMaterials.isEmpty()) item {
                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.MenuBook, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(if (selectedFolderId == null) "从一份英语资料开始" else "这个文件夹还是空的",
                                style = MaterialTheme.typography.titleLarge)
                            Text("导入 PDF、EPUB 或 TXT，也可以先创建文件夹整理资料。")
                        }
                    }
                }
                items(visibleFolders, key = { "folder:${it.id}" }) { folder ->
                    var menu by remember(folder.id) { mutableStateOf(false) }
                    OutlinedCard(onClick = { onSelectFolder(folder.id) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp)) {
                                Text(folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                val children = folders.count { it.parentId == folder.id }
                                val files = materials.count { it.folderId == folder.id }
                                Text("$children 个文件夹 · $files 份资料", style = MaterialTheme.typography.bodySmall)
                            }
                            Box {
                                IconButton({ menu = true }, enabled = !busy) { Icon(Icons.Default.MoreVert, "文件夹选项") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text("重命名") }, { menu = false; editingFolder = folder })
                                    DropdownMenuItem({ Text("移动到文件夹") }, { menu = false; movingFolder = folder })
                                    DropdownMenuItem({ Text("删除文件夹") }, { menu = false; deletingFolder = folder })
                                }
                            }
                        }
                    }
                }
                items(visibleMaterials, key = { "material:${it.id}" }) { item ->
                    var menu by remember(item.id) { mutableStateOf(false) }
                    OutlinedCard(onClick = { model.open(item) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                Text("${item.format.uppercase()}  ·  ${locationLabel(item, item.section)}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Box {
                                IconButton({ menu = true }, enabled = !busy) { Icon(Icons.Default.MoreVert, "资料选项") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text("重命名") }, { menu = false; editingMaterial = item })
                                    DropdownMenuItem({ Text("移动到文件夹") }, { menu = false; movingMaterial = item })
                                    DropdownMenuItem({ Text("删除资料") }, { menu = false; deletingMaterial = item })
                                }
                            }
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        }
    }

    if (createFolder) NameDialog("新建文件夹", "", { createFolder = false }) { name ->
        model.createFolder(name, selectedFolderId); createFolder = false
    }
    editingFolder?.let { folder -> NameDialog("重命名文件夹", folder.name, { editingFolder = null }) { name ->
        model.renameFolder(folder, name); editingFolder = null
    } }
    editingMaterial?.let { item -> NameDialog("重命名资料", item.title, { editingMaterial = null }) { name ->
        model.renameMaterial(item, name); editingMaterial = null
    } }
    deletingFolder?.let { folder -> AlertDialog(onDismissRequest = { deletingFolder = null },
        title = { Text("删除“${folder.name}”？") },
        text = { Text("其中的资料和子文件夹会移到上一级，笔记会保留。") },
        confirmButton = { TextButton({ model.deleteFolder(folder); deletingFolder = null }) { Text("删除文件夹") } },
        dismissButton = { TextButton({ deletingFolder = null }) { Text("取消") } }) }
    deletingMaterial?.let { item -> AlertDialog(onDismissRequest = { deletingMaterial = null },
        title = { Text("删除“${item.title}”？") },
        text = { Text("资料文件及其关联的批注和笔记都会从本机删除。") },
        confirmButton = { TextButton({ model.deleteMaterial(item); deletingMaterial = null }) { Text("删除资料") } },
        dismissButton = { TextButton({ deletingMaterial = null }) { Text("取消") } }) }
    movingMaterial?.let { item ->
        val destination = remember(item.id) { mutableStateOf(item.folderId) }
        DestinationDialog("移动资料", folders, null, destination.value, { destination.value = it },
            { model.moveMaterial(item, destination.value); movingMaterial = null }, { movingMaterial = null })
    }
    movingFolder?.let { folder ->
        val blocked = remember(folders, folder.id) { folderDescendants(folders, folder.id) + folder.id }
        val destination = remember(folder.id) { mutableStateOf(folder.parentId) }
        DestinationDialog("移动文件夹", folders.filterNot { it.id in blocked }, folder.id, destination.value,
            { destination.value = it }, { model.moveFolder(folder, destination.value); movingFolder = null },
            { movingFolder = null })
    }
}

@Composable
private fun NameDialog(title: String, initial: String, dismiss: () -> Unit, save: (String) -> Unit) {
    var name by remember(title, initial) { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("名称") }) },
        confirmButton = { TextButton({ save(name) }, enabled = name.trim().isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}

@Composable
private fun DestinationDialog(
    title: String,
    folders: List<StudyFolder>,
    excludedFolderId: String?,
    initial: String?,
    select: (String?) -> Unit,
    confirm: () -> Unit,
    dismiss: () -> Unit,
) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(initial == null, { select(null) })
                    Text("资料库根目录", Modifier.clickable { select(null) })
                }
            }
            items(folders.filterNot { it.id == excludedFolderId }, key = { it.id }) { folder ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(initial == folder.id, { select(folder.id) })
                    Text(folderPath(folders, folder.id).joinToString(" / ") { it.name },
                        Modifier.clickable { select(folder.id) })
                }
            }
        }
    }, confirmButton = { TextButton(confirm) { Text("移动") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}

private fun folderPath(folders: List<StudyFolder>, folderId: String?): List<StudyFolder> {
    val byId = folders.associateBy { it.id }
    val path = mutableListOf<StudyFolder>()
    val visited = mutableSetOf<String>()
    var current = folderId?.let(byId::get)
    while (current != null && visited.add(current.id)) {
        path += current
        current = current.parentId?.let(byId::get)
    }
    return path.asReversed()
}

private fun folderDescendants(folders: List<StudyFolder>, folderId: String): Set<String> {
    val descendants = mutableSetOf<String>()
    val pending = ArrayDeque(listOf(folderId))
    while (pending.isNotEmpty()) {
        val parent = pending.removeFirst()
        folders.filter { it.parentId == parent }.forEach { child ->
            if (descendants.add(child.id)) pending.addLast(child.id)
        }
    }
    return descendants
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
    var aiAssistant by rememberSaveable(material.id) { mutableStateOf(false) }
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
                for ((mode, label) in listOf(PaperTool.Select to "选文", PaperTool.Pen to "笔",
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
            TextButton({ edit("note", selected ?: model.pageAnchor()) }) { Text("写批注") }
            TextButton({ sheet = true }) { Text("学习笔记") }
            TextButton({ model.prepareAssistant(); aiAssistant = true }) { Text("AI 助手") }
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
                            it.onWord = { offset ->
                                model.selectWord(offset)
                                if (model.selection != null) sheet = true
                            }
                            it.onSelection = { from, to ->
                                model.selectRange(from, to)
                                if (model.selection != null) sheet = true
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
                        if (model.selection != null) sheet = true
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
    if (aiAssistant) ModalBottomSheet(onDismissRequest = { aiAssistant = false }) {
        AiAssistantPanel(model)
    }
}

@Composable
private fun TextPage(model: StudyModel, size: Float, focusRequest: Int, focusTarget: Anchor?, showSelection: () -> Unit) {
    val source = model.text
    val scroll = key(model.section) { rememberScrollState() }
    var layout by remember(source) { mutableStateOf<TextLayoutResult?>(null) }
    var headerHeight by remember(source) { mutableIntStateOf(0) }
    var liveRange by remember(source) { mutableStateOf<IntRange?>(null) }
    val openSelection by rememberUpdatedState(showSelection)
    val topPadding = with(LocalDensity.current) { 26.dp.roundToPx() }
    val ranges = remember(model.notes, model.section) {
        model.notes.map { Anchor.decode(it.anchor) }.filter { it.section == model.section }
    }
    val selected = model.selection
    val active = model.activeSentence
    val annotated = remember(source, ranges, selected, active, liveRange) {
        buildAnnotatedString {
            append(source)
            ranges.forEach { if (it.start in 0 until it.end && it.end <= length)
                addStyle(SpanStyle(background = Color(0xFFE7EED6)), it.start, it.end)
            }
            val highlighted = liveRange ?: selected?.let { it.start until it.end }
            if (highlighted != null && highlighted.first >= 0 && highlighted.last in highlighted.first until length)
                addStyle(SpanStyle(background = Color(0xFFFFE594)), highlighted.first, highlighted.last + 1)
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
        Text(annotated, style = style, onTextLayout = { layout = it }, modifier = Modifier
            .pointerInput(source, model.section) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val result = layout ?: return@awaitEachGesture
                    val origin = result.getOffsetForPosition(down.position)
                    val trigger = if (down.type == PointerType.Mouse) down else awaitLongPressOrCancellation(down.id)
                    if (trigger == null) return@awaitEachGesture
                    var current = origin
                    if (down.type != PointerType.Mouse) {
                        trigger.consume()
                        liveRange = wordAt(source, origin)
                    }
                    try {
                        val completed = drag(trigger.id) { change ->
                            if (change.positionChanged()) {
                                current = (layout ?: result).getOffsetForPosition(change.position)
                                liveRange = minOf(origin, current) until maxOf(origin, current)
                                change.consume()
                            }
                        }
                        if (completed && current != origin) {
                            model.selectRange(origin, current)
                            openSelection()
                        } else if (completed && down.type != PointerType.Mouse) {
                            model.selectWord(origin)
                            openSelection()
                        }
                    } finally {
                        liveRange = null
                    }
                }
            }
            .pointerInput(source, model.section) {
                detectTapGestures { point ->
                    val offset = layout?.getOffsetForPosition(point) ?: return@detectTapGestures
                    if (wordAt(source, offset) != null) {
                        model.selectWord(offset)
                        openSelection()
                    }
                }
            })
        Spacer(Modifier.height(26.dp))
    }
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
            var rangeMenu by remember(selection) { mutableStateOf(false) }
            var noteMenu by remember(selection) { mutableStateOf(false) }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    SelectionContainer {
                        var expanded by remember(selection) { mutableStateOf(false) }
                        var expandedQuote by remember(selection) { mutableStateOf(false) }
                        Column {
                            Text(selection.quote, style = MaterialTheme.typography.titleMedium,
                                maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                                onTextLayout = { if (!expanded && it.hasVisualOverflow) expandedQuote = true })
                            if (expandedQuote) TextButton({ expanded = !expanded }) {
                                Text(if (expanded) "收起选文" else "展开选文")
                            }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        if (selection.start >= 0) Box {
                            TextButton({ rangeMenu = true }) { Text("扩选") }
                            DropdownMenu(rangeMenu, { rangeMenu = false }) {
                                for ((extent, label) in listOf(SelectionExtent.Sentence to "选整句",
                                    SelectionExtent.Paragraph to "选整段", SelectionExtent.PreviousSentence to "加前一句",
                                    SelectionExtent.NextSentence to "加后一句")) {
                                    DropdownMenuItem({ Text(label) }, {
                                        rangeMenu = false
                                        model.expandSelection(extent)
                                    })
                                }
                            }
                        }
                        TextButton(model::speakSelection) { Text("朗读选文") }
                        TextButton({ model.explain("自动讲解") }, enabled = !model.lookupBusy) { Text("AI 学习") }
                    }
                    if (model.lookupBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    if (model.turns.isNotEmpty()) AiConversation(model, selection)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        Box {
                            TextButton({ noteMenu = true }) { Text("添加笔记") }
                            DropdownMenu(noteMenu, { noteMenu = false }) {
                                DropdownMenuItem({ Text("收藏词句") }, {
                                    noteMenu = false
                                    model.note("word", model.explanation.ifBlank { selection.quote })
                                })
                                DropdownMenuItem({ Text("文字批注") }, { noteMenu = false; onNew("note") })
                                DropdownMenuItem({ Text("手写卡片") }, { noteMenu = false; onNew("card") })
                                if (selection.start >= 0) DropdownMenuItem({ Text("高亮选文") }, {
                                    noteMenu = false
                                    model.note("highlight", selection.quote)
                                })
                            }
                        }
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
private fun AiConversation(model: StudyModel, selection: Anchor) {
    var draft by remember(selection) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        model.turns.forEach { turn ->
            HorizontalDivider()
            Text(turn.question.label, style = MaterialTheme.typography.titleSmall)
            AiAnswerContent(turn.answer)
            TextButton({ model.note("ai", turn.answer.noteText, selection) }) { Text("保存解释") }
        }
        OutlinedTextField(draft, { if (it.length <= AI_QUESTION_LIMIT) draft = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("追问当前选文") }, maxLines = 3)
        Button({ model.followUp(draft); draft = "" }, enabled = !model.lookupBusy && draft.isNotBlank()) {
            Text("发送追问")
        }
    }
}

@Composable
private fun AiAssistantPanel(model: StudyModel) {
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("AI 助手", style = MaterialTheme.typography.headlineSmall)
        if (model.assistantPassage.selection.isNotBlank()) {
            Text("结合当前选文", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            Text(model.assistantPassage.selection, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
        } else {
            Text("直接输入问题开始对话。此对话只在当前资料打开期间保留。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (model.assistantTurns.isEmpty()) item {
                Text("可以提问语法、表达、写作或学习方法。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(model.assistantTurns) { _, turn ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(turn.question.followUp, style = MaterialTheme.typography.titleSmall)
                    AiAnswerContent(turn.answer)
                    TextButton({ model.saveAssistantAnswer(turn.answer) }) { Text("保存回答到笔记") }
                }
            }
            if (model.lookupBusy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        OutlinedTextField(draft, { if (it.length <= AI_QUESTION_LIMIT) draft = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("问 AI") }, minLines = 1, maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = {
                if (draft.isNotBlank() && !model.lookupBusy) {
                    model.askAssistant(draft)
                    draft = ""
                }
            }))
        Button({ model.askAssistant(draft); draft = "" },
            enabled = !model.lookupBusy && draft.isNotBlank(), modifier = Modifier.align(Alignment.End)) {
            Text(if (model.lookupBusy) "正在回答…" else "发送")
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun AiAnswerContent(answer: AiAnswer) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (answer.sections.isEmpty()) AiFallback(answer.fallback)
            for ((title, lines) in answer.sections) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    for (line in lines) Text(if (lines.size > 1) "• $line" else line,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private val fallbackBold = Regex("""\*\*(.+?)\*\*|__(.+?)__""")
private val tableRule = Regex("""[ :|\-]+""")

@Composable
private fun AiFallback(value: String) {
    value.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isNotEmpty() && !tableRule.matches(trimmed)) {
            val text = trimmed.removePrefix("### ").removePrefix("## ").removePrefix("# ")
                .let { if (it.startsWith("- ")) "• " + it.drop(2) else it }
                .trim('|').split('|').joinToString("   ") { it.trim() }
            Text(buildAnnotatedString {
                var end = 0
                for (match in fallbackBold.findAll(text)) {
                    append(text.substring(end, match.range.first))
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(match.groupValues[1].ifEmpty { match.groupValues[2] })
                    }
                    end = match.range.last + 1
                }
                append(text.substring(end))
            }, style = MaterialTheme.typography.bodyMedium)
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
            Text("查询时会将选文、附近文字及该选文最近 6 轮问答发送给你配置的服务。")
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
