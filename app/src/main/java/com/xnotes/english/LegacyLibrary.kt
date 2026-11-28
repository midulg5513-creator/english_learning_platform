package com.xnotes.english

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.Bookmark
import com.xnotes.core.model.Document
import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TextItem
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.pdf.TextQuad
import com.xnotes.core.stroke.Sample
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.format.DocumentCodec
import com.xnotes.platform.AndroidImageCodec
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.PdfImporter
import com.xnotes.platform.PdfSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal object LegacyLibrary {
    private data class Folder(val name: String, val parent: String?)
    private data class Material(val id: String, val title: String, val type: String, val section: Int, val folder: String?)
    private data class Note(val kind: String, val anchor: JSONObject, val body: String, val created: Long) {
        val page get() = anchor.getInt("section")
        val quote get() = anchor.optString("quote")
    }

    @Synchronized
    fun migrate(context: Context): Boolean {
        val database = context.getDatabasePath("study.db")
        if (!database.isFile) return false
        val prefs = context.getSharedPreferences("english-migration", Context.MODE_PRIVATE)
        if (prefs.getBoolean("library", false)) return false
        val root = AppStorageDocumentsProvider.rootDir(context)
        val published = root.listFiles().orEmpty().any { File(it, ".legacy-study").isFile }
        if (published) {
            prefs.edit().putBoolean("library", true).apply()
            return false
        }

        SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val folders = mutableMapOf<String, Folder>()
            val hasFolders = db.version >= 2
            if (hasFolders) db.rawQuery("SELECT id, name, parentId FROM StudyFolder ORDER BY created, id", null).use { rows ->
                while (rows.moveToNext()) folders[rows.getString(0)] = Folder(rows.getString(1), rows.getString(2))
            }
            val folderColumn = if (hasFolders) "folderId" else "NULL"
            val materials = db.rawQuery("SELECT id, title, format, section, $folderColumn FROM Material ORDER BY added, id", null).use { rows ->
                buildList {
                    while (rows.moveToNext()) add(Material(rows.getString(0), rows.getString(1),
                        rows.getString(2), rows.getInt(3), rows.getString(4)))
                }
            }
            if (materials.isEmpty() && folders.isEmpty()) return false
            // Build a sibling tree on the same volume, then publish it in one rename.
            val stage = File(root, ".study-import-" + UUID.randomUUID())
            check(stage.mkdir()) { "无法创建资料迁移目录" }
            try {
                val directories = mutableMapOf<String, File>()
                val pending = LinkedHashMap(folders)
                while (pending.isNotEmpty()) {
                    val ready = pending.filterValues { it.parent == null || it.parent in directories }
                    check(ready.isNotEmpty()) { "旧资料库的文件夹层级无效" }
                    for ((id, folder) in ready) {
                        val parent = directories[folder.parent] ?: stage
                        directories[id] = freeFile(parent, folder.name).also { check(it.mkdir()) }
                        pending.remove(id)
                    }
                }
                val measurer = AndroidTextMeasurer()
                for (item in materials) {
                    require(item.type in setOf("pdf", "epub", "txt"))
                    val id = UUID.fromString(item.id).toString()
                    val source = File(context.filesDir, "library/$id." + item.type)
                    val notes = db.rawQuery(
                        "SELECT kind, anchor, body, created FROM Annotation WHERE materialId = ? ORDER BY created, id",
                        arrayOf(item.id),
                    ).use { rows ->
                        buildList {
                            while (rows.moveToNext()) add(Note(rows.getString(0), JSONObject(rows.getString(1)),
                                rows.getString(2), rows.getLong(3)))
                        }
                    }
                    val folder = directories[item.folder] ?: stage
                    if (item.type == "pdf") {
                        val target = freeFile(folder, item.title, ".xnote")
                        val pdf = PdfSource.open(source)
                        try {
                            val document = PdfImporter.import(pdf)
                            if (item.section in document.pages.indices) {
                                document.bookmarks += Bookmark(item.section, "上次阅读位置")
                            }
                            val overflow = notes.filterNot { addPdfNote(document, it) }
                            appendNotePages(document, overflow, measurer)
                            val codec = DocumentCodec(AndroidImageCodec(), measurer) { _, page -> pdf.pageGeometry(page) }
                            target.outputStream().use { codec.write(document, it) }
                        } finally {
                            pdf.close()
                        }
                    } else {
                        source.copyTo(freeFile(folder, item.title, "." + item.type))
                        if (notes.isNotEmpty()) {
                            val document = Document()
                            appendNotePages(document, notes, measurer)
                            writeNote(document, freeFile(folder, item.title + " - 批注", ".xnote"), measurer)
                        }
                    }
                }
                File(stage, ".legacy-study").createNewFile()
                check(stage.renameTo(freeFile(root, "旧版资料"))) { "无法保存迁移后的资料" }
                prefs.edit().putBoolean("library", true).apply()
                return true
            } finally {
                if (stage.exists()) stage.deleteRecursively()
            }
        }
    }

    private fun addPdfNote(document: Document, note: Note): Boolean {
        val page = document.pages.getOrNull(note.page) ?: return false
        if (note.kind == "ink") {
            page.items += stroke(JSONObject(note.body), page.width, page.height)
            return true
        }
        if (note.kind == "card") return false
        val rects = note.anchor.optJSONArray("rects") ?: return false
        val scale = 72.0 / document.dpi
        val boxes = (0 until rects.length()).map { index ->
            val rect = rects.getJSONArray(index)
            TextQuad((rect.getDouble(0) * page.width * scale).toFloat(),
                (rect.getDouble(1) * page.height * scale).toFloat(),
                (rect.getDouble(2) * page.width * scale).toFloat(),
                (rect.getDouble(3) * page.height * scale).toFloat(), 0)
        }
        if (boxes.isEmpty()) return false
        page.markups += TextMarkup(TextMarkup.newId(), MarkupType.HIGHLIGHT, Rgba(245, 201, 78, 255),
            .30, boxes, note.quote, note.body.takeUnless { note.kind == "highlight" },
            note.created, note.created)
        return true
    }

    private fun appendNotePages(document: Document, notes: List<Note>, measurer: AndroidTextMeasurer) {
        for (note in notes) {
            val page = Page.blank(PageSize.A4, Orientation.PORTRAIT, document.dpi)
            val margin = document.dpi * .5
            val heading = "原资料位置 ${note.page + 1}" + if (note.quote.isBlank()) "" else "\n" + note.quote
            if (note.kind == "card" || note.kind == "ink") {
                page.items += TextItem(Pt(margin, margin), page.width - 2 * margin, heading, measurer = measurer)
                val inks = if (note.kind == "card") JSONArray(note.body) else JSONArray().put(JSONObject(note.body))
                val width = page.width - 2 * margin
                for (index in 0 until inks.length()) {
                    page.items += stroke(inks.getJSONObject(index), width, width / 1.65, margin, page.height * .45)
                }
                document.pages += page
            } else {
                // Size continuation pages by the actual text layout, so long saved AI answers remain visible.
                val body = if (note.kind == "highlight") heading else heading + "\n\n" + note.body
                val box = TextItem(Pt(margin, margin), page.width - 2 * margin, body, measurer = measurer)
                page.items += box
                page.height = maxOf(page.height, box.bounds().bottom + margin)
                document.pages += page
            }
        }
    }

    private fun stroke(ink: JSONObject, width: Double, height: Double, x: Double = 0.0, y: Double = 0.0): Stroke {
        val marker = ink.optBoolean("marker")
        val points = ink.getJSONArray("points")
        val samples = List(points.length()) { index ->
            val point = points.getJSONArray(index)
            Sample(x + point.getDouble(0) * width, y + point.getDouble(1) * height, point.getDouble(2))
        }
        return Stroke(if (marker) Tool.HIGHLIGHTER else Tool.PEN,
            ToolConfig(baseWidth = minOf(width, height) * if (marker) .018 else .004,
                rgba = if (marker) Rgba(235, 181, 33, 255) else Rgba(28, 52, 69, 255)), samples)
    }

    private fun writeNote(document: Document, file: File, measurer: AndroidTextMeasurer) {
        file.outputStream().use { DocumentCodec(AndroidImageCodec(), measurer).write(document, it) }
    }

    private fun freeFile(parent: File, original: String, suffix: String = ""): File {
        val stem = original.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) '_' else it }
            .joinToString("").trim(' ', '.').take(65).ifBlank { "资料" }
        var candidate = File(parent, stem + suffix)
        var n = 2
        while (candidate.exists()) {
            candidate = File(parent, "$stem ($n)$suffix")
            n++
        }
        return candidate
    }
}
