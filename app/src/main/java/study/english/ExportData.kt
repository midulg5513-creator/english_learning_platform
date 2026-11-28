package study.english

import android.net.Uri
import androidx.room.withTransaction
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ExportData(private val store: StudyStore) {
    private val resolver = store.context.contentResolver

    suspend fun markdown(item: Material, dest: Uri) {
        val notes = store.dao.snapshot(item.id)
        output(dest) { out ->
            out.bufferedWriter().use { writer ->
                writer.appendLine("# ${item.title}")
                notes.forEach { note ->
                    val anchor = Anchor.decode(note.anchor)
                    writer.appendLine().appendLine("## ${label(note.kind)} · ${anchor.section + 1}")
                    if (anchor.quote.isNotBlank()) writer.appendLine("> ${anchor.quote.replace("\n", "\n> ")}")
                    if (note.kind != "ink" && note.kind != "card") writer.appendLine(note.body)
                }
            }
        }
    }

    suspend fun pdf(item: Material, dest: Uri) {
        require(item.format == "pdf")
        val notes = store.dao.snapshot(item.id).groupBy { Anchor.decode(it.anchor).section }
        val temp = File.createTempFile("annotated", ".pdf", store.context.cacheDir)
        try {
            PDDocument.load(store.file(item), MemoryUsageSetting.setupTempFileOnly()).use { document ->
                notes.forEach { (index, pageNotes) ->
                    if (index !in 0 until document.numberOfPages) return@forEach
                    val page = document.getPage(index)
                    val box = page.cropBox
                    val rotation = Math.floorMod(page.rotation, 360)
                    val width = if (rotation % 180 == 0) box.width else box.height
                    val height = if (rotation % 180 == 0) box.height else box.width
                    val transform = when (rotation) {
                        90 -> Matrix(0f, 1f, -1f, 0f, box.upperRightX, box.lowerLeftY)
                        180 -> Matrix(-1f, 0f, 0f, -1f, box.upperRightX, box.upperRightY)
                        270 -> Matrix(0f, -1f, 1f, 0f, box.lowerLeftX, box.upperRightY)
                        else -> Matrix.getTranslateInstance(box.lowerLeftX, box.lowerLeftY)
                    }
                    PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                        stream.transform(transform)
                        pageNotes.forEach { note ->
                            val anchor = Anchor.decode(note.anchor)
                            if (note.kind == "ink") drawStroke(stream, Ink.decode(note.body), width, height)
                            else {
                                stream.saveGraphicsState()
                                stream.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = .30f })
                                stream.setNonStrokingColor(245, 201, 78)
                                anchor.rects.forEach { rect ->
                                    stream.addRect(rect.left * width, (1 - rect.bottom) * height,
                                        (rect.right - rect.left) * width, (rect.bottom - rect.top) * height)
                                    stream.fill()
                                }
                                stream.restoreGraphicsState()
                                if (note.kind != "highlight" && note.kind != "card") {
                                    val annotation = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText()
                                    annotation.contents = (anchor.quote + "\n" + note.body).trim()
                                    annotation.titlePopup = label(note.kind)
                                    val rect = anchor.rects.firstOrNull()
                                    val x = (rect?.right ?: .92f).coerceIn(.03f, .94f) * width
                                    val y = (1 - (rect?.top ?: .06f)).coerceIn(.05f, .95f) * height
                                    val point = transform.transformPoint(x, y)
                                    annotation.rectangle = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(point.x, point.y, 18f, 18f)
                                    page.annotations.add(annotation)
                                }
                            }
                        }
                    }
                }
                document.save(temp)
            }
            output(dest) { out -> temp.inputStream().use { it.copyTo(out) } }
        } finally { temp.delete() }
    }

    private fun drawStroke(stream: PDPageContentStream, ink: Ink, width: Float, height: Float) {
        if (ink.points.isEmpty()) return
        stream.saveGraphicsState()
        if (ink.marker) {
            stream.setGraphicsStateParameters(PDExtendedGraphicsState().apply { strokingAlphaConstant = .28f })
            stream.setStrokingColor(235, 181, 33)
        } else stream.setStrokingColor(28, 52, 69)
        stream.setLineCapStyle(1)
        val points = if (ink.points.size == 1) ink.points + ink.points.first().let { it.copy(x = it.x + .0001f) } else ink.points
        points.zipWithNext().forEach { (a, b) ->
            stream.setLineWidth(minOf(width, height) * if (ink.marker) .018f else .0016f + .0014f * (a.pressure + b.pressure))
            stream.moveTo(a.x * width, (1 - a.y) * height)
            stream.lineTo(b.x * width, (1 - b.y) * height)
            stream.stroke()
        }
        stream.restoreGraphicsState()
    }

    suspend fun backup(dest: Uri) {
        val materials = store.dao.materials().first()
        val folders = store.dao.folders().first()
        val folderRecords = JSONArray(folders.map { folder ->
            JSONObject().put("id", folder.id).put("name", folder.name).put("parentId", folder.parentId ?: JSONObject.NULL)
                .put("created", folder.created)
        })
        val records = JSONArray()
        materials.forEach { item ->
            val notes = JSONArray(store.dao.snapshot(item.id).map {
                JSONObject().put("kind", it.kind).put("anchor", JSONObject(it.anchor))
                    .put("body", it.body).put("created", it.created)
            })
            records.put(JSONObject().put("id", item.id).put("format", item.format).put("title", item.title)
                .put("section", item.section).put("added", item.added)
                .put("folderId", item.folderId ?: JSONObject.NULL).put("notes", notes))
        }
        output(dest) { out ->
            ZipOutputStream(out.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("study.json"))
                zip.write(JSONObject().put("version", 2).put("folders", folderRecords)
                    .put("materials", records).toString().toByteArray())
                zip.closeEntry()
                materials.forEach { item ->
                    zip.putNextEntry(ZipEntry("documents/${item.id}.${item.format}"))
                    store.file(item).inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    suspend fun restore(source: Uri) {
        val temp = File.createTempFile("study", ".zip", store.context.cacheDir)
        val copied = mutableListOf<File>()
        var complete = false
        try {
            val input = resolver.openInputStream(source) ?: error("无法打开备份")
            input.use { src -> temp.outputStream().use { src.copyLimited(it, 1_000_000_000) } }
            ZipFile(temp).use { zip ->
                val manifest = zip.getEntry("study.json") ?: error("备份缺少清单")
                val bytes = java.io.ByteArrayOutputStream()
                zip.getInputStream(manifest).use { it.copyLimited(bytes, 32L * 1024 * 1024) }
                val meta = JSONObject(bytes.toString("UTF-8"))
                val version = meta.getInt("version")
                require(version in 1..2) { "此备份版本需要较新的应用" }
                val folderRecords = if (version >= 2) meta.optJSONArray("folders") ?: JSONArray() else JSONArray()
                val records = meta.getJSONArray("materials")
                require(records.length() <= 1000) { "备份中的资料过多" }
                require(folderRecords.length() <= 2000) { "备份中的文件夹过多" }
                var total = 0L
                store.database.withTransaction {
                    val folderIds = mutableMapOf<String, String>()
                    for (index in 0 until folderRecords.length()) {
                        val obj = folderRecords.getJSONObject(index)
                        val oldId = UUID.fromString(obj.getString("id")).toString()
                        require(folderIds.put(oldId, UUID.randomUUID().toString()) == null) { "备份中的文件夹 ID 重复" }
                    }
                    val pendingFolders = (0 until folderRecords.length()).map { folderRecords.getJSONObject(it) }.toMutableList()
                    val addedFolderIds = mutableSetOf<String>()
                    while (pendingFolders.isNotEmpty()) {
                        val ready = pendingFolders.filter { obj ->
                            obj.isNull("parentId") || obj.getString("parentId") in addedFolderIds
                        }
                        require(ready.isNotEmpty()) { "备份中的文件夹层级无效" }
                        ready.forEach { obj ->
                            val oldId = UUID.fromString(obj.getString("id")).toString()
                            val name = obj.getString("name").trim()
                            require(name.isNotBlank() && name.length <= 60) { "备份中的文件夹名称无效" }
                            val parentId = if (obj.isNull("parentId")) null else {
                                val oldParent = UUID.fromString(obj.getString("parentId")).toString()
                                require(oldParent in folderIds) { "备份中的上级文件夹不存在" }
                                require(oldParent in addedFolderIds) { "备份中的文件夹层级无效" }
                                folderIds.getValue(oldParent)
                            }
                            store.dao.addFolder(StudyFolder(folderIds.getValue(oldId), name, parentId,
                                obj.optLong("created", System.currentTimeMillis())))
                            addedFolderIds += oldId
                        }
                        pendingFolders.removeAll(ready.toSet())
                    }
                    for (index in 0 until records.length()) {
                        val obj = records.getJSONObject(index)
                        val oldId = UUID.fromString(obj.getString("id")).toString()
                        val format = obj.getString("format")
                        require(format in setOf("pdf", "epub", "txt"))
                        val folderId = if (version >= 2 && !obj.isNull("folderId")) {
                            val oldFolderId = UUID.fromString(obj.getString("folderId")).toString()
                            require(oldFolderId in folderIds) { "资料所在文件夹不存在" }
                            folderIds.getValue(oldFolderId)
                        } else null
                        val material = Material(UUID.randomUUID().toString(), obj.getString("title"), format,
                            obj.getLong("added"), obj.getInt("section").coerceAtLeast(0), folderId)
                        val file = store.file(material).also { copied.add(it) }
                        val document = zip.getEntry("documents/$oldId.$format") ?: error("备份缺少原始资料")
                        zip.getInputStream(document).use { src -> file.outputStream().use {
                            total += src.copyLimited(it, minOf(150L * 1024 * 1024, 1_000_000_000 - total))
                        } }
                        store.validate(material)
                        val notes = obj.getJSONArray("notes")
                        val parsed = List(notes.length()) {
                            val note = notes.getJSONObject(it)
                            val kind = note.getString("kind")
                            require(kind in setOf("ink", "card", "note", "highlight", "word", "ai"))
                            val anchor = Anchor.decode(note.getJSONObject("anchor").toString())
                            val body = note.getString("body")
                            if (kind == "ink") Ink.decode(body)
                            if (kind == "card") decodeCard(body)
                            Annotation(materialId = material.id, kind = kind, anchor = anchor.encode(),
                                body = body, created = note.getLong("created"))
                        }
                        store.dao.add(material)
                        store.dao.saveAll(parsed)
                    }
                }
                complete = true
            }
        } finally { temp.delete(); if (!complete) copied.forEach { it.delete() } }
    }

    private fun output(dest: Uri, action: (java.io.OutputStream) -> Unit) {
        val out = resolver.openOutputStream(dest, "wt") ?: error("无法写入所选位置")
        out.use(action)
    }
}

fun label(kind: String) = when (kind) {
    "ink" -> "页上笔迹"
    "card" -> "手写卡片"
    "word" -> "生词"
    "ai" -> "AI 解释"
    "highlight" -> "高亮"
    else -> "文字批注"
}

fun encodeCard(inks: List<Ink>) = JSONArray(inks.map { JSONObject(it.encode()) }).toString()
fun decodeCard(raw: String): List<Ink> = JSONArray(raw).let { array ->
    List(array.length()) { Ink.decode(array.getJSONObject(it).toString()) }
}
