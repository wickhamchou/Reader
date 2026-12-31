package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.IndexedText
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KindleBookTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun kf8InsertsFragmentsAtBytePositionsBeforeRenderingHtml() = runBlocking {
        val prefix = "<html><body><h1>卷"
        val middle = "</h1><p>文"
        val skeleton = "$prefix$middle</p></body></html>".toByteArray()
        val heading = "一".toByteArray()
        val text = "字".toByteArray()
        val content = skeleton + heading + text + "ignored stylesheet".toByteArray()
        val header = ByteBuffer.allocate(280)
            .putShort(0, 1).putInt(4, content.size).putShort(8, 1)
            .putInt(16, 0x4d4f4249).putInt(20, 264).putInt(28, 65001).putInt(36, 8)
            .putInt(248, 2).putInt(252, 4)
        val index = ByteBuffer.allocate(192).putInt(0, 0x494e4458).putInt(24, 1).array()
        val fragments = entries(
            entry(prefix.toByteArray().size.toString(), 15, 0, 0, 0, 0, heading.size),
            entry(((prefix + middle).toByteArray().size + heading.size).toString(), 15, 0, 0, 1, heading.size, text.size),
        )
        val skeletons = entries(entry("SKEL0000000000", 10, 2, 2, 0, skeleton.size, 0, skeleton.size))
        val records = listOf(header.array(), content, index, fragments, index, skeletons)
        val book = ByteBuffer.allocate(80 + 8 * records.size + records.sumOf { it.size })
        book.position(60)
        book.put("BOOKMOBI".toByteArray()).putShort(76, records.size.toShort())
        book.position(80 + 8 * records.size)
        for ((i, record) in records.withIndex()) book.putInt(78 + i * 8, book.position()).put(record)
        val file = folder.newFile("chapters.azw3")
        file.writeBytes(book.array())
        val normalized = importDocument(file, BookFormat.Azw3, null)
        val result = IndexedText.open(folder.root, normalized.charCount)
        assertEquals("卷一\n文字\n", result.read(0).text)
        assertEquals(listOf(Chapter("卷一", 0)), result.chapters().last())
    }

    // The fixture keeps every variable-length number below 128 (one terminating byte).
    private fun entry(label: String, control: Int, vararg values: Int) =
        byteArrayOf(label.length.toByte()) + label.toByteArray() + control.toByte() +
            ByteArray(values.size) { (values[it] or 128).toByte() }

    private fun entries(vararg entries: ByteArray): ByteArray {
        val table = 192 + entries.sumOf { it.size }
        val page = ByteBuffer.allocate(table + 4 + entries.size * 2)
            .putInt(0, 0x494e4458).putInt(20, table).putInt(24, entries.size).putInt(table, 0x49445854)
        page.position(192)
        for ((i, entry) in entries.withIndex()) page.putShort(table + 4 + 2 * i, page.position().toShort()).put(entry)
        return page.array()
    }
}
