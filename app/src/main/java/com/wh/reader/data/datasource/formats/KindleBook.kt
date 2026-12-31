package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private fun checkBook(ok: Boolean) {
    if (!ok) throw UnsupportedBookException()
}

private fun ByteBuffer.u16(offset: Int) = getShort(offset).toInt() and 0xffff
private fun ByteBuffer.u32(offset: Int) = getInt(offset).toLong() and 0xffffffffL

/** The Palm database directory uses big-endian absolute file positions. Only read records
 * referenced by the text stream, compression dictionary or the visible illustrations. */
internal suspend fun readKindle(source: File, out: BookWriter) {
    RandomAccessFile(source, "r").use { input ->
        input.seek(60)
        val kind = String(ByteArray(8).also(input::readFully), Charsets.US_ASCII)
        checkBook(kind == "BOOKMOBI" || kind == "TEXtREAd")
        input.seek(76)
        val count = input.readUnsignedShort()
        val starts = LongArray(count + 1) { i ->
            if (i == count) input.length() else (input.readLong() ushr 32)
        }
        fun record(i: Int): ByteArray {
            checkBook(i in 0 until count)
            val size = starts[i + 1] - starts[i]
            checkBook(size in 1L..MAX_PART.toLong())
            input.seek(starts[i])
            return ByteArray(size.toInt()).also(input::readFully)
        }
        val header = ByteBuffer.wrap(record(0))
        checkBook(header.limit() >= 16 && header.u16(12) == 0)
        val palm = kind == "TEXtREAd"
        val compression = header.u16(0)
        val size = header.getInt(4)
        val blocks = header.u16(8)
        checkBook(blocks in 1 until count && size in 1..(32 * 1024 * 1024))
        if (!palm) checkBook(header.limit() >= 112 && header.getInt(16) == 0x4d4f4249)
        val huff = if (compression == 17480) {
            val first = header.getInt(112)
            val records = header.getInt(116)
            checkBook(records in 2..128 && first in 1..count - records)
            KindleDictionary(record(first), List(records - 1) { record(first + it + 1) })
        } else null
        val flags = if (!palm && header.getInt(20) >= 228 && header.limit() >= 244) header.u16(242) else 0
        val body = ByteArrayOutputStream(size)
        for (i in 1..blocks) {
            currentCoroutineContext().ensureActive()
            val data = record(i)
            val length = textLength(data, flags)
            val block = when (compression) {
                1 -> data.copyOf(length)
                2 -> palmDoc(data, length)
                17480 -> checkNotNull(huff).decode(data, length)
                else -> throw UnsupportedBookException()
            }
            body.write(block, 0, minOf(block.size, size - body.size()))
        }
        val charset = when {
            palm -> charset("windows-1252")
            header.getInt(28) == 65001 -> Charsets.UTF_8
            header.getInt(28) == 1252 -> charset("windows-1252")
            else -> charset("GB18030")
        }
        val firstImage = if (palm) -1 else header.getInt(108)
        fun image(src: String): ByteArray? {
            val id = if (src.startsWith("kindle:embed:")) src.substringAfterLast(':').substringBefore('?').toIntOrNull(32)
                else src.toIntOrNull()
            return if (firstImage > 0 && id != null && id in 1..count - firstImage) record(firstImage + id - 1) else null
        }
        if (!palm && header.getInt(36) == 8 && header.limit() >= 256 &&
            header.getInt(248) > 0 && header.getInt(252) > 0
        ) {
            val fragments = kindleIndex(header.getInt(248), ::record).iterator()
            val skeletons = kindleIndex(header.getInt(252), ::record)
            val bytes = body.toByteArray()
            var end = 0
            for (skeleton in skeletons) {
                currentCoroutineContext().ensureActive()
                val start = skeleton.number()
                val length = skeleton.number()
                checkBook(start >= end && length in 1..bytes.size - start)
                val chapter = ByteArrayOutputStream(length)
                var cursor = start
                var inserted = 0
                repeat(skeleton.count) {
                    checkBook(fragments.hasNext())
                    val fragment = fragments.next()
                    fragment.number() // CNCX selector
                    fragment.number() // file number
                    fragment.number() // sequence number
                    val offset = fragment.number()
                    val sizeInBytes = fragment.number()
                    // Insertion points refer to the reassembled stream, while fragment
                    // offsets refer to the storage immediately following this skeleton.
                    val split = fragment.label - inserted
                    val base = start + length
                    checkBook(split in cursor..base && offset <= bytes.size - base)
                    checkBook(sizeInBytes <= bytes.size - base - maxOf(inserted, offset))
                    chapter.write(bytes, cursor, split - cursor)
                    chapter.write(bytes, base + offset, sizeInBytes)
                    inserted += sizeInBytes
                    cursor = split
                }
                chapter.write(bytes, cursor, start + length - cursor)
                end = start + length + inserted
                renderHtml(chapter.toString(charset.name()), out, ::image)
            }
            checkBook(end > 0 && !fragments.hasNext())
            return
        }
        val raw = body.toString(charset.name()).trimEnd('\u0000')
        if (palm && !raw.contains("<html", ignoreCase = true)) {
            out.text(raw)
        } else {
            renderHtml(raw.substringBefore("\u0000"), out, ::image)
        }
    }
}

/** Standard KF8 SKEL and FRAG indexes have one control byte per entry. Offsets are
 * byte positions, so decoding characters has to wait until the page is assembled. */
private fun kindleIndex(first: Int, record: (Int) -> ByteArray) = sequence {
    val index = ByteBuffer.wrap(record(first))
    checkBook(index.limit() >= 28 && index.getInt(0) == 0x494e4458) // INDX
    val pages = index.getInt(24)
    checkBook(pages in 1..65535)
    for (page in 1..pages) {
        val data = ByteBuffer.wrap(record(first + page))
        checkBook(data.limit() >= 28 && data.getInt(0) == 0x494e4458)
        val table = data.getInt(20)
        val count = data.getInt(24)
        checkBook(table in 28..data.limit() - 4 && data.getInt(table) == 0x49445854) // IDXT
        checkBook(count in 1..(data.limit() - table - 4) / 2)
        for (i in 0 until count) {
            val offset = table + 4 + i * 2
            val start = data.u16(offset)
            val end = if (i + 1 < count) data.u16(offset + 2) else table
            checkBook(start in 28 until end && end <= table)
            yield(KindleEntry(data.array(), start, end))
        }
    }
}

private class KindleEntry(private val data: ByteArray, start: Int, private val end: Int) {
    private var pos = start
    val label: Int
    val count: Int

    init {
        val length = data[pos++].toInt() and 255
        checkBook(pos + length < end)
        val name = String(data, pos, length, Charsets.US_ASCII)
        pos += length
        val control = data[pos++].toInt() and 255
        if (name.startsWith("SKEL")) {
            label = -1
            // Some producers duplicate both the fragment count and the byte range.
            checkBook(control == 5 || control == 10)
            count = number()
            if (control == 10) number()
        } else {
            checkBook(control == 15)
            label = name.toIntOrNull() ?: throw UnsupportedBookException()
            checkBook(label >= 0)
            count = 0
        }
    }

    fun number(): Int {
        var value = 0
        while (pos < end) {
            val next = data[pos++].toInt()
            checkBook(value <= Int.MAX_VALUE ushr 7)
            value = (value shl 7) or (next and 127)
            if (next < 0) return value
        }
        throw UnsupportedBookException()
    }
}

private fun palmDoc(data: ByteArray, size: Int): ByteArray {
    val decoded = ByteArray(65536)
    var n = 0
    var p = 0
    fun read(): Int {
        checkBook(p < size)
        return data[p++].toInt() and 255
    }
    while (p < size) {
        checkBook(n < decoded.size - 10)
        when (val command = read()) {
            in 1..8 -> repeat(command) { decoded[n++] = read().toByte() }
            in 128..191 -> {
                val pair = ((command and 63) shl 8) or read()
                val back = pair ushr 3
                checkBook(back in 1..n)
                repeat((pair and 7) + 3) {
                    decoded[n] = decoded[n - back]
                    n++
                }
            }
            in 192..255 -> {
                decoded[n++] = 32
                decoded[n++] = (command xor 128).toByte()
            }
            else -> decoded[n++] = command.toByte()
        }
    }
    return decoded.copyOf(n)
}

/** HUFF supplies prefix lengths and canonical ranges; CDIC phrases may refer to shorter
 * encoded phrases. Cache expanded phrases and bound both recursion and output. */
private class KindleDictionary(table: ByteArray, records: List<ByteArray>) {
    private val codes = ByteBuffer.wrap(table)
    private val shortTable = codes.getInt(8)
    private val longTable = codes.getInt(12)
    private class Phrase(var data: ByteArray, var complete: Boolean)
    private val phrases = ArrayList<Phrase>()
    private var bytesCached = 0

    init {
        checkBook(codes.getInt(0) == 0x48554646)
        for (record in records) {
            val chunk = ByteBuffer.wrap(record)
            checkBook(chunk.getInt(0) == 0x43444943)
            val bits = chunk.getInt(12)
            checkBook(bits in 1..16)
            val total = chunk.getInt(8)
            checkBook(total in 1..262144)
            repeat(minOf(1 shl bits, total - phrases.size)) { i ->
                val start = 16 + chunk.u16(16 + i * 2)
                val tag = chunk.u16(start)
                val end = start + 2 + (tag and 32767)
                checkBook(end <= record.size)
                phrases.add(Phrase(record.copyOfRange(start + 2, end), tag >= 32768))
            }
        }
    }

    fun decode(data: ByteArray, length: Int, depth: Int = 0): ByteArray {
        checkBook(depth < 32 && length <= 65536)
        val result = ByteArrayOutputStream()
        var bit = 0
        while (bit < length * 8) {
            val start = bit ushr 3
            var prefix = 0L
            for (i in start..start + 4) {
                prefix = (prefix shl 8) or (if (i < length) data[i].toLong() and 255L else 0L)
            }
            prefix = (prefix ushr (8 - (bit and 7))) and 0xffffffffL
            val slot = codes.u32(shortTable + (prefix ushr 24).toInt() * 4)
            var width = (slot and 31).toInt()
            checkBook(width > 0)
            var maximum = slot ushr 8
            if ((slot and 128) == 0L) {
                while (width <= 32 && (prefix ushr (32 - width)) < codes.u32(longTable + (width - 1) * 8)) width++
                checkBook(width <= 32)
                maximum = codes.u32(longTable + (width - 1) * 8 + 4)
            }
            bit += width
            if (bit > length * 8) break
            val index = maximum - (prefix ushr (32 - width))
            checkBook(index in 0L until phrases.size.toLong())
            val phrase = phrases[index.toInt()]
            if (!phrase.complete) {
                phrase.data = decode(phrase.data, phrase.data.size, depth + 1)
                bytesCached += phrase.data.size
                checkBook(bytesCached <= MAX_PART)
                phrase.complete = true
            }
            checkBook(result.size() + phrase.data.size <= 65536)
            result.write(phrase.data)
        }
        return result.toByteArray()
    }
}

/** Extra record data is length-tagged from the end; bit zero denotes a split UTF-8 suffix. */
private fun textLength(data: ByteArray, flags: Int): Int {
    var end = data.size
    repeat((flags ushr 1).countOneBits()) {
        var size = 0
        for (i in maxOf(0, end - 4) until end) {
            val b = data[i].toInt()
            if (b < 0) size = 0
            size = (size shl 7) or (b and 127)
        }
        checkBook(size in 1..end)
        end -= size
    }
    if (flags and 1 != 0 && end > 0) end -= (data[end - 1].toInt() and 3) + 1
    checkBook(end >= 0)
    return end
}
