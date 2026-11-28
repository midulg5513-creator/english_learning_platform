package study.english

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        val model = ViewModelProvider(this)[StudyModel::class.java]
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF226154), secondary = Color(0xFF775A22),
                background = Color(0xFFF7F9F6), surface = Color(0xFFFCFDF9),
                surfaceVariant = Color(0xFFE8EEE8)
            )) { StudyApp(model) }
        }
    }
}

class StudyModel(application: Application) : AndroidViewModel(application) {
    private val store = StudyStore(application)
    private val prefs = AiPreferences(application)
    private val ai = StudyAi()
    val library = store.dao.materials().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val folders = store.dao.folders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var config by mutableStateOf(prefs.read()); private set
    var material by mutableStateOf<Material?>(null); private set
    var notes by mutableStateOf(emptyList<Annotation>()); private set
    var section by mutableIntStateOf(0); private set
    var pages by mutableIntStateOf(0); private set
    var chapters by mutableStateOf(emptyList<Section>()); private set
    var page by mutableStateOf<PdfPage?>(null); private set
    var selection by mutableStateOf<Anchor?>(null); private set
    var turns by mutableStateOf(emptyList<AiTurn>()); private set
    var assistantTurns by mutableStateOf(emptyList<AiTurn>()); private set
    var assistantPassage by mutableStateOf(AiPassage("")); private set
    var assistantAnchor by mutableStateOf<Anchor?>(null); private set
    private var assistantPrepared = false
    val explanation get() = turns.lastOrNull()?.answer?.noteText.orEmpty()
    var lookupBusy by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf("")
    var activeSentence by mutableStateOf<Sentence?>(null); private set
    var playing by mutableStateOf(false); private set
    var speed by mutableFloatStateOf(1f)
    var loop by mutableStateOf(false)
    var showVocabulary by mutableStateOf(false)
    val text get() = page?.text ?: chapters.getOrNull(section)?.text.orEmpty()
    private var pageJob: Job? = null
    private var pendingWrite: Job? = null
    private var writeRevision = 0
    private var aiJob: Job? = null
    private var assistantJob: Job? = null
    private var pdf: PdfSession? = null
    private var speechId = ""
    private var speechIndex = -1
    private var nextSection = false
    private var manualSpeech = false
    private var speechLinesFor = ""
    private var speechLines = emptyList<Sentence>()
    private val reader = ReadAloud(application, ::spoken)
    private val undo = ArrayDeque<Pair<List<Annotation>, List<Annotation>>>()
    private val redo = ArrayDeque<Pair<List<Annotation>, List<Annotation>>>()
    var undoAvailable by mutableStateOf(false); private set
    var redoAvailable by mutableStateOf(false); private set

    fun import(uri: Uri, folderId: String? = null) = operation { open(store.import(uri, folderId)) }

    fun createFolder(name: String, parentId: String?) = operation {
        val cleaned = name.trim()
        require(cleaned.isNotBlank()) { "文件夹名称不能为空" }
        require(cleaned.length <= 60) { "文件夹名称不能超过 60 个字符" }
        require(parentId == null || folders.value.any { it.id == parentId }) { "目标文件夹不存在" }
        store.dao.addFolder(StudyFolder(UUID.randomUUID().toString(), cleaned, parentId))
    }

    fun renameFolder(folder: StudyFolder, name: String) = operation {
        val cleaned = name.trim()
        require(cleaned.isNotBlank()) { "文件夹名称不能为空" }
        require(cleaned.length <= 60) { "文件夹名称不能超过 60 个字符" }
        store.dao.renameFolder(folder.id, cleaned)
    }

    fun moveFolder(folder: StudyFolder, parentId: String?) = operation {
        val foldersById = folders.value.associateBy { it.id }
        var ancestor = parentId
        while (ancestor != null) {
            require(ancestor != folder.id) { "不能把文件夹移动到自身或其子文件夹" }
            ancestor = foldersById[ancestor]?.parentId
        }
        store.dao.moveFolder(folder.id, parentId)
    }

    fun deleteFolder(folder: StudyFolder) = operation {
        store.database.withTransaction {
            store.dao.moveFolderMaterials(folder.id, folder.parentId)
            store.dao.moveChildFolders(folder.id, folder.parentId)
            store.dao.deleteFolder(folder.id)
        }
        message = "文件夹已删除，里面的资料和子文件夹已移到上一级"
    }

    fun renameMaterial(item: Material, title: String) = operation {
        val cleaned = title.trim()
        require(cleaned.isNotBlank()) { "文件名不能为空" }
        require(cleaned.length <= 180) { "文件名不能超过 180 个字符" }
        store.dao.renameMaterial(item.id, cleaned)
    }

    fun moveMaterial(item: Material, folderId: String?) = operation {
        require(folderId == null || folders.value.any { it.id == folderId }) { "目标文件夹不存在" }
        store.dao.moveMaterial(item.id, folderId)
    }

    fun deleteMaterial(item: Material) = operation {
        store.delete(item)
        message = "资料和关联笔记已删除"
    }

    private fun operation(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "操作失败" }
            finally { busy = false }
        }
    }

    fun open(item: Material) {
        close()
        material = item
        pageJob = viewModelScope.launch {
            try {
                pendingWrite?.join()
                notes = store.dao.snapshot(item.id)
                if (item.format == "pdf") {
                    val session = withContext(Dispatchers.IO) { PdfSession(store.file(item)) }
                    pdf = session
                    pages = session.pageCount
                } else {
                    chapters = withContext(Dispatchers.IO) { readSections(store.file(item), item.format) }
                    pages = chapters.size
                }
                load(item.section.coerceIn(0, maxOf(0, pages - 1)))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "无法打开资料"; close() }
        }
    }

    private suspend fun load(index: Int) {
        val item = material ?: return
        section = index
        page = null
        val session = pdf
        if (session != null) page = withContext(Dispatchers.IO) { session.page(index, 2200) }
        store.dao.position(item.id, index)
    }

    fun jump(index: Int, anchor: Anchor? = null, resume: Boolean = false) {
        if (index !in 0 until pages) return
        if (!resume) stop()
        updateSelection(null)
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            try {
                if (index != section || (pdf != null && page == null)) load(index)
                if (anchor != null) updateSelection(anchor)
                if (resume && nextSection) {
                    if (sentences(text).isEmpty() && section + 1 < pages) jump(section + 1, resume = true)
                    else { nextSection = false; speak(0) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { stop(); message = e.message ?: "无法加载原文" }
        }
    }

    fun close() {
        stop()
        updateSelection(null)
        resetAssistant()
        val oldJob = pageJob
        oldJob?.cancel()
        val old = pdf
        if (old != null) viewModelScope.launch(Dispatchers.IO) { oldJob?.join(); old.close() }
        pdf = null
        material = null
        page = null
        section = 0
        pages = 0
        chapters = emptyList()
        notes = emptyList()
        undo.clear(); redo.clear(); updateHistory()
    }

    private fun updateSelection(anchor: Anchor?) {
        if (anchor != selection) resetLookup()
        selection = anchor
    }

    private fun resetLookup() {
        aiJob?.cancel()
        lookupBusy = false
        turns = emptyList()
    }

    private fun resetAssistant() {
        assistantJob?.cancel()
        assistantTurns = emptyList()
        assistantPassage = AiPassage("")
        assistantAnchor = null
        assistantPrepared = false
    }

    fun prepareAssistant() {
        val anchor = selection
        val passage = anchor?.let(::passageFor) ?: AiPassage("")
        if (!assistantPrepared || passage != assistantPassage) assistantTurns = emptyList()
        assistantPassage = passage
        assistantAnchor = anchor
        assistantPrepared = true
    }

    fun askAssistant(question: String) {
        val prompt = question.trim()
        if (prompt.isBlank() || lookupBusy) return
        if (prompt.length > AI_QUESTION_LIMIT) {
            message = "问题不能超过 $AI_QUESTION_LIMIT 个字符"
            return
        }
        val history = assistantTurns
        lookupBusy = true
        assistantJob?.cancel()
        assistantJob = viewModelScope.launch {
            try {
                val answer = ai.explain(config, assistantPassage,
                    AiQuestion("自由提问", prompt), history)
                ensureActive()
                assistantTurns = (history + AiTurn(AiQuestion("自由提问", prompt), answer))
                    .takeLast(AI_HISTORY_LIMIT)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "AI 问答失败" }
            finally { if (isActive) lookupBusy = false }
        }
    }

    fun saveAssistantAnswer(answer: AiAnswer) {
        note("ai", answer.noteText, assistantAnchor ?: pageAnchor())
    }

    private fun passageFor(position: Anchor): AiPassage {
        if (position.start !in 0 until position.end || position.end > text.length) {
            return AiPassage(position.quote)
        }
        return AiPassage(
            position.quote.ifBlank { text.substring(position.start, position.end) },
            text.substring((position.start - 400).coerceAtLeast(0), position.start),
            text.substring(position.end, (position.end + 400).coerceAtMost(text.length)),
        )
    }

    fun selectWord(offset: Int) {
        val range = wordAt(text, offset) ?: return
        selectRange(range.first, range.last + 1)
    }

    fun selectRange(from: Int, to: Int) {
        val source = text
        val range = trimRange(source, minOf(from, to), maxOf(from, to)) ?: return
        val start = range.first
        val end = range.last + 1
        val chapter = chapters.getOrNull(section)
        val locator = if (material?.format == "epub" && chapter != null) epubLocator(chapter, start, end) else ""
        updateSelection(Anchor(section, start, end, source.substring(start, end),
            page?.boxes(start, end).orEmpty(), chapter?.resource.orEmpty(), locator))
    }

    fun expandSelection(extent: SelectionExtent) {
        val selected = selection ?: return
        val range = expandRange(text, selected.start, selected.end, extent, currentSentences(),
            page?.paragraphStarts.orEmpty()) ?: return
        selectRange(range.first, range.last + 1)
    }
    fun manual(value: String) { if (value.isNotBlank()) updateSelection(Anchor(section, quote = value.trim())) }
    fun pageAnchor() = Anchor(section, resource = chapters.getOrNull(section)?.resource.orEmpty())

    fun explain(kind: String) = ask(AiQuestion(kind))

    fun followUp(question: String) {
        if (turns.isEmpty() || question.isBlank()) return
        ask(AiQuestion(turns.last().question.kind, question.trim()))
    }

    private fun ask(question: AiQuestion) {
        if (lookupBusy) return
        val position = selection ?: return
        val passage = passageFor(position)
        if (passage.selection.isBlank()) return
        if (passage.selection.length > AiPassage.MAX_SELECTION) {
            message = "选文超过 ${AiPassage.MAX_SELECTION} 字符，请缩小范围后查询"
            return
        }
        val history = turns
        lookupBusy = true
        aiJob = viewModelScope.launch {
            try {
                val answer = ai.explain(config, passage, question, history)
                ensureActive()
                turns = (history + AiTurn(question, answer)).takeLast(AI_HISTORY_LIMIT)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "查询失败" }
            finally { if (isActive) lookupBusy = false }
        }
    }

    fun saveConfig(input: AiSettings, test: Boolean) = operation {
        if (test) { ai.test(input); message = "AI 服务连接成功" }
        else {
            withContext(Dispatchers.IO) { prefs.save(input) }
            val saved = prefs.read()
            if (saved != config) { resetLookup(); resetAssistant() }
            config = saved
            message = "AI 设置已保存"
        }
    }

    fun note(kind: String, body: String, anchor: Anchor = selection ?: pageAnchor(), existing: Annotation? = null) {
        val id = material?.id ?: return
        if (body.isBlank()) return
        val value = existing?.copy(body = body) ?: Annotation(materialId = id, anchor = anchor.encode(), kind = kind, body = body)
        change(listOf(value), listOfNotNull(existing))
    }

    fun erase(ids: Set<String>) { change(emptyList(), notes.filter { it.id in ids }) }
    private fun change(add: List<Annotation>, remove: List<Annotation>) {
        if (add.isEmpty() && remove.isEmpty()) return
        undo.addLast(add to remove)
        redo.clear()
        updateHistory()
        write(add, remove)
    }

    private fun write(add: List<Annotation>, remove: List<Annotation>) {
        val id = material?.id ?: return
        val replaced = (add + remove).mapTo(hashSetOf()) { it.id }
        notes = (notes.filterNot { it.id in replaced } + add)
            .sortedWith(compareBy({ it.created }, { it.id }))
        val previous = pendingWrite
        val revision = ++writeRevision
        pendingWrite = viewModelScope.launch {
            previous?.join()
            try {
                store.database.withTransaction { store.dao.deleteAll(remove); store.dao.saveAll(add) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (material?.id == id) {
                    message = "保存笔记失败，已重新读取本机笔记"
                    undo.clear()
                    redo.clear()
                    updateHistory()
                }
            }
            if (material?.id == id && revision == writeRevision) {
                val saved = try {
                    store.dao.snapshot(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    message = "无法读取本机笔记"
                    return@launch
                }
                if (material?.id == id && revision == writeRevision) notes = saved
            }
        }
    }

    fun undo() { undo.removeLastOrNull()?.let { (added, removed) -> redo.addLast(added to removed); write(removed, added) }; updateHistory() }
    fun redo() { redo.removeLastOrNull()?.let { (added, removed) -> undo.addLast(added to removed); write(added, removed) }; updateHistory() }
    private fun updateHistory() { undoAvailable = undo.isNotEmpty(); redoAvailable = redo.isNotEmpty() }

    fun toggleSpeech() {
        if (playing || nextSection) { stop(clear = false); return }
        val at = activeSentence?.start ?: selection?.start ?: 0
        val pieces = currentSentences()
        val index = pieces.indexOfFirst { it.end > at }.coerceAtLeast(0)
        speak(index)
    }

    fun speechMove(delta: Int) {
        val pieces = currentSentences()
        if (pieces.isEmpty()) return
        val index = (if (speechIndex >= 0) speechIndex + delta else 0).coerceIn(pieces.indices)
        speak(index)
    }

    fun speakSelection() {
        val selected = selection ?: return
        if (selected.quote.isBlank()) return
        stop()
        manualSpeech = true
        startSpeech(selected.quote)
    }

    private fun speak(index: Int) {
        val line = currentSentences().getOrNull(index)
        if (line == null) { stop(); message = "此处没有可朗读的正文"; return }
        manualSpeech = false
        speechIndex = index
        activeSentence = line
        startSpeech(line.text.replace(Regex("\\s+"), " "))
    }

    private fun startSpeech(value: String) {
        speechId = UUID.randomUUID().toString()
        try { reader.play(value, speed, speechId); playing = true }
        catch (e: Exception) { stop(); message = e.message.orEmpty() }
    }

    private fun spoken(id: String, ok: Boolean) {
        if (speechId != id || !playing) return
        if (!ok) { stop(); message = "英语语音播放失败"; return }
        when {
            manualSpeech -> stop()
            loop -> speak(speechIndex)
            speechIndex + 1 < currentSentences().size -> speak(speechIndex + 1)
            section + 1 < pages -> { nextSection = true; jump(section + 1, resume = true) }
            else -> stop()
        }
    }

    private fun stop(clear: Boolean = true) {
        speechId = ""
        nextSection = false
        reader.stop()
        playing = false
        if (clear) { activeSentence = null; speechIndex = -1 }
    }

    private fun currentSentences(): List<Sentence> {
        val source = text
        if (speechLinesFor != source) {
            speechLinesFor = source
            speechLines = sentences(source)
        }
        return speechLines
    }

    fun export(uri: Uri, kind: String) = operation {
        val item = material
        pendingWrite?.join()
        withContext(Dispatchers.IO) {
            when (kind) {
                "pdf" -> ExportData(store).pdf(requireNotNull(item), uri)
                "md" -> ExportData(store).markdown(requireNotNull(item), uri)
                else -> ExportData(store).backup(uri)
            }
        }
        message = "导出完成"
    }

    fun restore(uri: Uri) = operation {
        close()
        pendingWrite?.join()
        withContext(Dispatchers.IO) { ExportData(store).restore(uri) }
        message = "备份已导入"
    }

    override fun onCleared() { reader.close(); pdf?.close() }
}
