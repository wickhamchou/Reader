package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RtfAndChmTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun rtfUsesFontEncodingAndUnicodeWhileIgnoringMetadata() = runBlocking {
        val file = folder.newFile("book.rtf")
        file.writeText(
            """{\rtf1\ansi\ansicpg936{\fonttbl{\f0 Arial;}}{\info{\title Hidden}}""" +
                """\pard\outlinelevel0 River\par\pard \'d6\'d0\'ce\'c4 {\b \u20320?\u22909?}\line \{End\}}""",
        )
        val normalized = importDocument(file, BookFormat.Rtf, null)
        val book = IndexedText.open(folder.root, normalized.charCount)
        assertEquals("River\n中文 你好\n{End}\n", book.read(0).text)
        assertEquals(listOf(Chapter("River", 0)), book.chapters().last())
    }

    @Test
    fun rtfRejectsIncompleteBinaryData() {
        val file = folder.newFile("broken.rtf")
        file.writeText("""{\rtf1\ansi{\pict\pngblip\bin5000 short}}""")
        BookWriter(folder.root).use { writer ->
            assertTrue(runCatching { readRtf(file, writer) }.exceptionOrNull() is UnsupportedBookException)
        }
    }

    @Test
    fun chmUsesTopicOrderResolvesRelativeImagesAndRetainsUnlistedPages() = runBlocking {
        val toc = """<HTML><BODY><UL>
            <LI><OBJECT type="text/sitemap"><param name="Name" value="Start"><param name="Local" value="sub/b.htm"></OBJECT>
            <LI><OBJECT type="text/sitemap"><param name="Name" value="Finish"><param name="Local" value="a.htm"></OBJECT>
            </UL></BODY></HTML>"""
        val file = folder.newFile("book.chm")
        file.writeBytes(
            chm(
                "/a.htm" to "<p>last</p>",
                "/sub/b.htm" to """<p>first</p><img src="../x.png">""",
                "/note.htm" to "<title>Note</title><p>附</p>",
                "/x.png" to "image-content",
                "/toc.hhc" to toc,
            ),
        )
        val normalized = importDocument(file, BookFormat.Chm, null)
        val book = IndexedText.open(folder.root, normalized.charCount)
        assertEquals("first\n\uFFFC\nlast\n附\n", book.read(0).text)
        assertEquals("image-content", File(folder.root, "image-0").readText())
        assertEquals(
            listOf(Chapter("Start", 0), Chapter("Finish", 8), Chapter("Note", 13)),
            book.chapters().last(),
        )
    }

    // A minimal uncompressed ITSF document with one directory block, independent of Windows Help.
    private fun chm(vararg files: Pair<String, String>): ByteArray {
        val directory = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        val body = ByteBuffer.allocate(4096)
        fun number(value: Int) {
            if (value >= 128) directory.put((128 or (value shr 7)).toByte())
            directory.put((value and 127).toByte())
        }
        directory.put("PMGL".toByteArray()).putInt(0).putInt(0).putInt(-1).putInt(-1)
        for ((path, text) in files) {
            val bytes = text.toByteArray()
            number(path.length)
            directory.put(path.toByteArray())
            number(0)
            number(body.position())
            number(bytes.size)
            body.put(bytes)
        }
        directory.putInt(4, directory.remaining())
        val result = ByteBuffer.allocate(96 + 84 + 512 + body.position()).order(ByteOrder.LITTLE_ENDIAN)
        result.put("ITSF".toByteArray()).putInt(3).putInt(96).putInt(1).putInt(0).putInt(0x409)
        result.position(72)
        result.putLong(96).putLong(84 + 512).putLong(96 + 84 + 512)
        result.put("ITSP".toByteArray()).putInt(1).putInt(84).putInt(10).putInt(512)
        result.putInt(2).putInt(1).putInt(-1).putInt(0).putInt(0).putInt(-1).putInt(1).putInt(0x409)
        result.position(96 + 84)
        result.put(directory.array()).put(body.array(), 0, body.position())
        return result.array()
    }
}
