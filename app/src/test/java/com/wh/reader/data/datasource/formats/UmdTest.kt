package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.UnsupportedBookException
import com.wh.reader.data.datasource.readBookChapters
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UmdTest {
    @get:Rule val folder = TemporaryFolder()

    private fun fixture(type: Int = 1, body: DataOutputStream.() -> Unit): File {
        val source = folder.newFile("book.umd")
        DataOutputStream(source.outputStream()).use {
            it.writeInt(0x899B9ADE.toInt())
            it.section(1, byteArrayOf(type.toByte(), 0, 0))
            it.body()
            it.section(12, ByteArray(4))
        }
        return source
    }

    private fun DataOutputStream.section(tag: Int, payload: ByteArray) {
        write(byteArrayOf('#'.code.toByte(), tag.toByte(), 0, 0, (payload.size + 5).toByte()))
        write(payload)
    }

    private fun DataOutputStream.block(bytes: ByteArray, id: Int = 1) {
        write('$'.code)
        writeInt(Integer.reverseBytes(id))
        writeInt(Integer.reverseBytes(bytes.size + 9))
        write(bytes)
    }

    private fun compressed(bytes: ByteArray): ByteArray {
        val buffer = ByteArrayOutputStream()
        DeflaterOutputStream(buffer).use { it.write(bytes) }
        return buffer.toByteArray()
    }

    @Test
    fun decodesAcrossBlocksAndMapsChapterOffsetsAfterLineNormalization() {
        val first = "启程\u2029沿岸\r\n行舟🛶\u2029"
        val rest = "春风拂面。".repeat(800)
        val bytes = (first + rest).toByteArray(Charsets.UTF_16LE)
        val source = fixture {
            section(0x83, byteArrayOf(1, 0, 0, 0))
            block(byteArrayOf(0, 0, 0, 0, (first.length * 2).toByte(), 0, 0, 0))
            section(0x84, byteArrayOf(2, 0, 0, 0))
            block(byteArrayOf(4) + "启程".toByteArray(Charsets.UTF_16LE) +
                byteArrayOf(4) + "到岸".toByteArray(Charsets.UTF_16LE), id = 2)
            val split = (first.indexOf("🛶") + 1) * 2
            block(compressed(bytes.copyOfRange(0, split)), id = 3)
            section(0xf1, ByteArray(16))
            block(compressed(bytes.copyOfRange(split, bytes.size)), id = 4)
            section(0x82, byteArrayOf(1, 5, 0, 0, 0))
            block(byteArrayOf(0, 1), id = 5)
        }
        val writer = BookWriter(folder.root)
        writer.use { readUmd(source, it) }
        val normalizedFirst = "启程\n沿岸\n行舟🛶\n"
        val output = writer.body.readText()
        assertEquals("$normalizedFirst$rest\n", output)
        writer.finish()
        assertEquals(
            listOf(Chapter("启程", 0L), Chapter("到岸", normalizedFirst.length.toLong())),
            readBookChapters(folder.root, output.length.toLong()),
        )
    }

    @Test
    fun keepsComicAttachmentsSeparateFromTheCover() {
        val page = byteArrayOf(-1, -40, -1, -39)
        val source = fixture(type = 2) {
            section(0x0e, ByteArray(4))
            block(page)
            block(page, id = 2)
            section(0x82, byteArrayOf(1, 3, 0, 0, 0))
            block(byteArrayOf(1), id = 3)
        }
        val writer = BookWriter(folder.root)
        writer.use { readUmd(source, it) }
        assertTrue(writer.fixedLayout)
        assertEquals(2, writer.imageCount)
        assertArrayEquals(page, File(folder.root, "image-1").readBytes())
    }

    @Test(expected = UnsupportedBookException::class)
    fun rejectsOutOfFileRecordBeforeAllocatingIt() {
        val source = fixture {
            write('$'.code)
            writeInt(0)
            writeInt(Integer.reverseBytes(Int.MAX_VALUE))
        }
        BookWriter(folder.root).use { readUmd(source, it) }
    }
}
