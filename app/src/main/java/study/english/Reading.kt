package study.english

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.select.NodeVisitor
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile

data class Section(val title: String, val text: String, val resource: String = "")
data class Glyph(val start: Int, val end: Int, val bounds: Bounds)
data class PdfPage(val bitmap: Bitmap, val text: String, val glyphs: List<Glyph>, val paragraphStarts: List<Int>)

private data class PdfText(val text: String, val glyphs: List<Glyph>, val paragraphStarts: List<Int>)

class PdfSession(file: File) : AutoCloseable {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try { PdfRenderer(descriptor) } catch (e: Exception) {
        descriptor.close()
        throw IllegalArgumentException("无法打开此 PDF（文件损坏或受密码保护）", e)
    }
    private val document = try { PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()) } catch (_: Exception) { null }
    val pageCount get() = renderer.pageCount

    @Synchronized fun page(index: Int, resolution: Int): PdfPage {
        val bitmap = renderer.openPage(index).use { page ->
            val scale = resolution.toFloat() / maxOf(page.width, page.height)
            Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                it.eraseColor(Color.WHITE)
                page.render(it, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
        val text = document?.let { runCatching { extract(it, index) }.getOrNull() }
        return PdfPage(bitmap, text?.text.orEmpty(), text?.glyphs.orEmpty(), text?.paragraphStarts.orEmpty())
    }

    @Synchronized override fun close() {
        try { renderer.close() } finally { document?.close() }
    }
}

private fun extract(doc: PDDocument, index: Int): PdfText {
    val page = doc.getPage(index)
    val crop = page.cropBox
    val rotation = Math.floorMod(page.rotation, 360)
    val content = StringBuilder()
    val glyphs = mutableListOf<Glyph>()
    val paragraphStarts = mutableListOf<Int>()
    val stripper = object : PDFTextStripper() {
        override fun writeParagraphStart() {
            if (paragraphStarts.lastOrNull() != content.length) paragraphStarts += content.length
            super.writeParagraphStart()
        }
        override fun writeString(text: String, positions: MutableList<TextPosition>) {
            positions.forEach { p ->
                val value = p.unicode.orEmpty()
                if (value.isEmpty()) return@forEach
                val matrix = p.textMatrix
                val x = matrix.translateX
                val y = matrix.translateY
                val length = kotlin.math.hypot(matrix.shearX, matrix.scaleY).coerceAtLeast(.01f)
                val scale = p.heightDir.coerceAtLeast(2f) / length
                val dx = matrix.shearX * scale
                val dy = matrix.scaleY * scale
                val corners = listOf(
                    x - .22f * dx to y - .22f * dy,
                    p.endX - .22f * dx to p.endY - .22f * dy,
                    x + dx to y + dy,
                    p.endX + dx to p.endY + dy
                ).map { (px, py) -> displayPoint(px, py, crop.width, crop.height, rotation) }
                glyphs += Glyph(content.length, content.length + value.length, Bounds(
                    corners.minOf { it.first }, corners.minOf { it.second },
                    corners.maxOf { it.first }, corners.maxOf { it.second }))
                content.append(value)
            }
        }
        override fun writeWordSeparator() { content.append(' ') }
        override fun writeLineSeparator() { content.append('\n') }
        override fun writeParagraphSeparator() { content.append('\n') }
    }
    stripper.sortByPosition = true
    stripper.startPage = index + 1
    stripper.endPage = index + 1
    stripper.getText(doc)
    return PdfText(content.toString(), glyphs, paragraphStarts)
}

fun readSections(file: File, format: String): List<Section> {
    if (format == "txt") {
        require(file.length() <= 10L * 1024 * 1024) { "TXT 文件不能超过 10 MB" }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(file.readBytes())).toString().removePrefix("\uFEFF")
        return splitText(text.replace("\r\n", "\n").replace('\r', '\n'))
    }
    return ZipFile(file).use { zip ->
        fun entry(path: String): String {
            val item = zip.getEntry(path) ?: error("EPUB 缺少文件：$path")
            return ByteArrayOutputStream().also { out ->
                zip.getInputStream(item).use { it.copyLimited(out, 8L * 1024 * 1024) }
            }.toString("UTF-8")
        }
        fun xml(path: String) = Jsoup.parse(entry(path), "", Parser.xmlParser())
        val root = xml("META-INF/container.xml").selectFirst("rootfile")?.attr("full-path")
            ?.takeIf { it.isNotBlank() } ?: error("EPUB 缺少目录")
        val packageDoc = xml(root)
        val fixedLayout = packageDoc.select("meta").any {
            it.attr("property") == "rendition:layout" && it.text() == "pre-paginated"
        }
        require(!fixedLayout) { "此版本支持可重排 EPUB" }
        val encryption = zip.getEntry("META-INF/encryption.xml")
        if (encryption != null) {
            require(xml(encryption.name).getElementsByAttribute("Algorithm").all {
                it.attr("Algorithm") in setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")
            }) { "此版本支持无 DRM 的 EPUB" }
        }
        val paths = packageDoc.select("manifest > item").associate { it.id() to it.attr("href") }
        val spine = packageDoc.select("spine > itemref").filter { it.attr("linear") != "no" }
        require(spine.size <= 2000) { "EPUB 章节数超过限制" }
        var total = 0
        spine.mapIndexedNotNull { index, ref ->
            val href = paths[ref.attr("idref")] ?: return@mapIndexedNotNull null
            val uri = URI(null, null, "/$root", null).resolve(href).normalize()
            require(uri.scheme == null && uri.host == null && !uri.path.startsWith("/../")) { "EPUB 目录无效" }
            val path = uri.path.removePrefix("/")
            val chapter = Jsoup.parse(entry(path))
            chapter.select("script,style,nav,svg").remove()
            val text = epubBodyText(chapter.body())
            total += text.length
            require(total <= 3_000_000) { "EPUB 正文超过大小限制" }
            val title = chapter.selectFirst("h1,h2,h3")?.text()?.takeIf { it.isNotBlank() }
                ?: chapter.title().ifBlank { "第 ${index + 1} 章" }
            if (text.isBlank()) null else Section(title, text, href)
        }
    }
}

private fun epubBodyText(body: Element): String {
    val text = StringBuilder()
    body.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            when (node) {
                is TextNode -> text.append(node.text())
                is Element -> if (node.isBlock || node.normalName() == "br") text.append('\n')
            }
        }

        override fun tail(node: Node, depth: Int) {
            if (node is Element && node.isBlock) text.append('\n')
        }
    })
    return text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
}

private fun splitText(text: String): List<Section> {
    val parts = mutableListOf<Section>()
    var start = 0
    while (start < text.length) {
        val limit = minOf(start + 8000, text.length)
        val divider = if (limit < text.length) text.lastIndexOf('\n', limit) else -1
        var end = if (divider > start + 4000) divider + 1 else limit
        if (end < text.length && text[end].isLowSurrogate()) end--
        parts += Section("第 ${parts.size + 1} 节", text.substring(start, end), "txt:$start")
        start = end
    }
    return parts
}

fun PdfPage.boxes(start: Int, end: Int): List<Bounds> =
    glyphs.filter { it.start < end && it.end > start }.map { it.bounds }
        .fold(mutableListOf()) { list, box ->
            val previous = list.lastOrNull()
            if (previous != null && kotlin.math.abs(previous.bottom - box.bottom) < .009f &&
                box.left >= previous.left && box.left - previous.right < .022f) {
                list[list.lastIndex] = Bounds(previous.left, minOf(previous.top, box.top),
                    maxOf(previous.right, box.right), maxOf(previous.bottom, box.bottom))
            } else list.add(box)
            list
        }
