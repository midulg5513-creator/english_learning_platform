package study.english

import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReadingTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun epubPreservesParagraphsAndInlineTextWithoutSourceNewlines() {
        val file = files.newFile("reading.epub")
        val entries = mapOf(
            "META-INF/container.xml" to
                """<container><rootfiles><rootfile full-path="book/index.opf"/></rootfiles></container>""",
            "book/index.opf" to
                """<package><manifest><item id="one" href="chapter.xhtml"/></manifest><spine><itemref idref="one"/></spine></package>""",
            "book/chapter.xhtml" to
                """<html><body><h1>Day One</h1><p>He <em>read</em> it.</p><p>She wrote.<br/>Then she left.</p></body></html>"""
        )
        ZipOutputStream(file.outputStream()).use { output ->
            for ((path, content) in entries) {
                output.putNextEntry(ZipEntry(path))
                output.write(content.toByteArray())
                output.closeEntry()
            }
        }
        val chapter = readSections(file, "epub").single()
        assertEquals("Day One", chapter.title)
        assertEquals("chapter.xhtml", chapter.resource)
        assertEquals("Day One\n\nHe read it.\n\nShe wrote.\n\nThen she left.", chapter.text)
    }

    @Test fun txtNormalizesLineEndingsAndRemovesTheUtf8Bom() {
        val file = files.newFile("reading.txt")
        file.writeText("\uFEFFFirst line.\r\nSecond line.\rThird line.")
        assertEquals("First line.\nSecond line.\nThird line.", readSections(file, "txt").single().text)
    }
}
