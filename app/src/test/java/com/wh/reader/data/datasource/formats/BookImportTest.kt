package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.NameRule
import com.wh.reader.data.datasource.loadNames
import com.wh.reader.data.datasource.saveNames
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun archive(vararg entries: Pair<String, String>) = tmp.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            for ((path, content) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private suspend fun open(source: File, format: BookFormat): IndexedText {
        val normalized = importDocument(source, format, null)
        return IndexedText.open(tmp.root, normalized.charCount)
    }

    @Test fun epubSpineAndFragmentNavigationUseTheActualUtf16Offsets() = runBlocking {
        val epub = archive(
            "META-INF/container.xml" to """<rootfile full-path="OPS/book.opf"/>""",
            "OPS/book.opf" to """<package><manifest>
            <item id="two" href="part/b.xhtml"/><item id="one" href="part/a%20b.xhtml"/>
            <item id="nav" href="toc/contents.xhtml" properties="nav"/></manifest>
            <spine><itemref idref="one"/><itemref idref="two"/></spine></package>""",
            "OPS/toc/contents.xhtml" to """<nav epub:type="toc">
            <a href="../part/a%20b.xhtml">春</a><a href="../part/b.xhtml#next">夏</a></nav>""",
            "OPS/part/b.xhtml" to """<p>旧章</p><p id="next">山风过境</p>""",
            "OPS/part/a b.xhtml" to """<p>🌸春日</p><script>should never appear</script>""",
        )
        val book = open(epub, BookFormat.Epub3)
        val body = book.read(0).text
        assertEquals("🌸春日\n旧章\n山风过境\n", body)
        val toc = book.chapters().last()
        assertEquals(listOf("春", "夏"), toc.map { it.title })
        assertEquals(body.indexOf("山风").toLong(), toc.last().position)
        assertEquals(toc.last().position, book.search("山风").last().hits.single().position)
    }

    @Test fun fb2ZipUsesBodyNotMetadataAndDoesNotExposeBase64() = runBlocking {
        val book = open(archive("本书.fb2" to """<FictionBook><description>metadata</description>
            <body><section><title><p>林深</p></title><p>云起</p><image l:href="#forest"/></section></body>
            <binary id="forest">aW1hZ2U=</binary></FictionBook>"""), BookFormat.Fb2Zip)
        assertEquals(BookFormat.Fb2Zip, BookFormat.of("本书.FB2.ZIP"))
        assertEquals("林深\n云起\n\uFFFC\n", book.read(0).text)
        assertEquals("林深", book.chapters().last().single().title)
        assertEquals("image", book.pages?.get(6)?.file?.readText())
    }

    @Test fun markdownKeepsOriginalSearchOffsetsAndRulesOnReopen() = runBlocking {
        val book = open(tmp.newFile().apply { writeText("# 故事\n\n**阿明**回家了。") }, BookFormat.Markdown)
        val rules = listOf(NameRule("阿明", "小明", false), NameRule("回家\\S", "", true, enabled = false))
        book.saveNames(rules)
        val reopened = IndexedText.open(tmp.root, book.charCount)
        assertEquals(rules, reopened.loadNames())
        assertEquals("故事\n阿明回家了。\n", reopened.read(0).text)
        assertNull(reopened.pages)
    }

    @Test fun palmDocBackReferencesAndSpaceCompression() = runBlocking {
        val data = byteArrayOf(65, 66, 67, 0x80.toByte(), 0x18, 0xe1.toByte())
        val bytes = ByteBuffer.allocate(110 + data.size).apply {
            position(60)
            put("TEXtREAd".toByteArray())
            position(76)
            putShort(2)
            putInt(94); putInt(1); putInt(110); putInt(2)
            putShort(2); putShort(0); putInt(8); putShort(1); putShort(4096); putInt(0)
            put(data)
        }.array()
        val book = open(tmp.newFile().apply { writeBytes(bytes) }, BookFormat.Prc)
        assertTrue(book.read(0).text.startsWith("ABCABC a"))
    }
}
