package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.MAX_CHAPTERS
import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.io.SequenceInputStream
import java.util.Enumeration
import java.util.zip.InflaterInputStream

private fun RandomAccessFile.intLe() = Integer.reverseBytes(readInt())

/** A length-delimited $ record. Keep its location, not its compressed text or bitmap, in memory. */
private class UmdBlock(private val start: Long, private val size: Int) {
    fun open(file: RandomAccessFile): InputStream {
        file.seek(start)
        return object : InputStream() {
            var remaining = size

            override fun read(): Int {
                if (remaining == 0) return -1
                remaining--
                return file.readUnsignedByte()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                if (remaining == 0) return -1
                val count = minOf(length, remaining)
                file.readFully(buffer, offset, count)
                remaining -= count
                return count
            }
        }
    }
}

/** UMD alternates short # sections with $ attachments. Only the first attachment after
 * a metadata section belongs to it; consecutive $ records hold the actual book. */
internal fun readUmd(source: File, out: BookWriter) = RandomAccessFile(source, "r").use { file ->
    if (file.readInt() != 0x899B9ADE.toInt()) throw UnsupportedBookException()
    val blocks = mutableListOf<UmdBlock>()
    val titles = mutableListOf<String>()
    var offsets = IntArray(0)
    var type = 0
    var section = 0
    while (file.filePointer < file.length()) {
        when (file.readUnsignedByte()) {
            '#'.code -> {
                section = file.readUnsignedByte() or (file.readUnsignedByte() shl 8)
                file.readUnsignedByte() // flags
                val size = file.readUnsignedByte() - 5
                if (size < 0 || size > file.length() - file.filePointer) throw UnsupportedBookException()
                val end = file.filePointer + size
                if (section == 1 && size > 0) type = file.readUnsignedByte()
                if (section == 0x0c) break // file size trailer
                file.seek(end)
            }
            '$'.code -> {
                file.intLe() // record ID
                val length = file.intLe()
                if (length < 9 || length - 9 > file.length() - file.filePointer) throw UnsupportedBookException()
                val size = length - 9
                val end = file.filePointer + size
                when (section) {
                    0x83 -> offsets = IntArray(minOf(size / 4, MAX_CHAPTERS)) { file.intLe() }
                    0x84 -> while (file.filePointer < end && titles.size < MAX_CHAPTERS) {
                        val bytes = file.readUnsignedByte()
                        if (bytes > end - file.filePointer) break
                        titles.add(String(ByteArray(bytes).also(file::readFully), Charsets.UTF_16LE))
                    }
                    0x81, 0x82, 0x87 -> Unit // block index, cover, optional metadata
                    else -> {
                        if (blocks.size >= 100_000) throw UnsupportedBookException()
                        blocks.add(UmdBlock(file.filePointer, size))
                    }
                }
                file.seek(end)
                section = 0
            }
            else -> throw UnsupportedBookException()
        }
    }
    if (blocks.isEmpty() || type !in 1..2) throw UnsupportedBookException()
    val chapters = offsets.zip(titles).filter { (offset, _) -> offset >= 0 }.associate { (offset, title) ->
        (if (type == 1) offset / 2 else offset) to title
    }
    if (type == 2) {
        out.fixedLayout = true
        blocks.forEachIndexed { index, block ->
            if (chapters.isEmpty()) out.chapter("第 ${index + 1} 页") else chapters[index]?.let(out::chapter)
            out.image(block.open(file))
        }
    } else {
        // Each block has its own zlib stream. A single UTF-16 decoder preserves characters and
        // surrogate pairs split across blocks; paragraph boundaries are independent of both.
        val parts = blocks.iterator()
        val stream = SequenceInputStream(object : Enumeration<InputStream> {
            override fun hasMoreElements() = parts.hasNext()
            override fun nextElement() = InflaterInputStream(parts.next().open(file))
        })
        InputStreamReader(stream, Charsets.UTF_16LE.newDecoder()).use { text ->
            val buffer = CharArray(8192)
            val starts = chapters.keys.sorted().iterator()
            var next = if (starts.hasNext()) starts.next() else -1
            val line = StringBuilder()
            var position = 0
            var afterCr = false
            fun emit() {
                out.text(line.toString())
                line.clear()
            }
            while (true) {
                val count = text.read(buffer)
                if (count < 0) break
                if (position + count > 128 * 1024 * 1024) throw UnsupportedBookException()
                for (i in 0 until count) {
                    if (position == next) {
                        if (line.isNotEmpty()) emit()
                        out.chapter(chapters.getValue(next))
                        next = if (starts.hasNext()) starts.next() else -1
                    }
                    position++
                    val c = buffer[i]
                    when (c) {
                        '\r', '\u2029', '\u2028' -> emit()
                        '\n' -> if (!afterCr) emit()
                        else -> line.append(c)
                    }
                    afterCr = c == '\r'
                    if (line.length >= 1_048_576 && !c.isHighSurrogate()) emit()
                }
            }
            if (line.isNotEmpty()) emit()
        }
    }
}
