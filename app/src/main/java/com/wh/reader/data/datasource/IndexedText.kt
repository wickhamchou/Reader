package com.wh.reader.data.datasource

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import com.wh.reader.data.datasource.formats.BookPages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class TextBlock(
    val index: Int,
    val start: Long,
    val text: String,
    val continuesPrevious: Boolean,
)

/** All logical positions are UTF-16 offsets in the normalized text, as used by Compose. */
class IndexedText private constructor(
    private val content: File,
    private val offsets: File,
    private val byteCount: Long,
    val blockCount: Int,
    val charCount: Long,
    internal val pages: BookPages?,
) {
    companion object {
        // TxtNormalizer stores one pair of Longs per block and a final pair at EOF.
        private const val ENTRY_SIZE = 16L
        private const val MAX_CHARS = 8193L // A surrogate pair may straddle the 8192-unit target.
        private const val CACHE_BLOCKS = 12

        suspend fun open(dir: File, charCount: Long): IndexedText = withContext(Dispatchers.IO) {
            val content = File(dir, "content.txt")
            val offsets = File(dir, "index.bin")
            val bytes = content.length()
            validate(content.isFile && content.canRead() && charCount > 0)
            RandomAccessFile(offsets, "r").use { index ->
                val size = index.length()
                val count = size / ENTRY_SIZE - 1
                validate(size % ENTRY_SIZE == 0L && count in 1L..Int.MAX_VALUE.toLong())
                validate(charCount in count..count * MAX_CHARS && bytes in charCount..charCount * 3)
                validate(index.readLong() == 0L && index.readLong() == 0L)
                index.seek(size - ENTRY_SIZE)
                validate(index.readLong() == charCount && index.readLong() == bytes)
                IndexedText(content, offsets, bytes, count.toInt(), charCount, BookPages.open(dir, charCount))
            }
        }

        private fun validate(valid: Boolean) {
            if (!valid) throw IOException("Invalid TXT content or index")
        }
    }

    private val cache = LinkedHashMap<Int, TextBlock>(CACHE_BLOCKS, 0.75f, true)
    private val lock = Mutex()
    // This handle owns an immutable private copy. Publish only finished scans, never
    // exposing a partly built index to another search or retaining old queries.
    @Volatile internal var lastSearch: MatchIndex? = null

    internal val directory: File get() = checkNotNull(content.parentFile)

    fun chapters(): Flow<List<Chapter>> = flow {
        emitAll(scanChapters(chapterRule()))
    }

    fun search(query: String, offset: Int = 0, limit: Int = 60): Flow<SearchPage> =
        scanMatches(query, offset, limit)

    suspend fun read(index: Int): TextBlock = lock.withLock {
        require(index in 0 until blockCount)
        cache[index] ?: withContext(Dispatchers.IO) {
            val range = RandomAccessFile(offsets, "r").use { it.rangeAt(index) }
            RandomAccessFile(content, "r").use { file ->
                validate(file.length() == byteCount)
                val hasPrevious = range.byteStart > 0
                file.seek(if (hasPrevious) range.byteStart - 1 else 0)
                val continued = hasPrevious && file.readUnsignedByte() != '\n'.code
                val bytes = ByteArray(range.bytes)
                file.readFully(bytes)
                val text = bytes.decodeToString(throwOnInvalidSequence = true)
                validate(text.length == range.chars)
                TextBlock(index, range.start, text, continued)
            }
        }.also { block ->
            cache[index] = block
            if (cache.size > CACHE_BLOCKS) cache.remove(cache.keys.first())
        }
    }

    /** Clamp stale progress and a slider at 100% to a readable block. */
    suspend fun blockAt(position: Long): Int = withContext(Dispatchers.IO) {
        val target = position.coerceIn(0L, charCount - 1)
        RandomAccessFile(offsets, "r").use { index ->
            var low = 0
            var high = blockCount
            while (low < high) {
                val mid = low + (high - low) / 2
                val range = index.rangeAt(mid)
                when {
                    target < range.start -> high = mid
                    target >= range.start + range.chars -> low = mid + 1
                    else -> return@use mid
                }
            }
            throw IOException("Missing TXT block")
        }
    }

    /** Scans use their own buffered streams and never displace blocks visible in the reader. */
    internal suspend fun scan(
        firstBlock: Int = 0,
        consume: suspend (start: Long, text: String) -> Boolean,
    ) {
        val body = content.inputStream()
        DataInputStream(body.buffered(64 * 1024)).use { input ->
            val buffer = ByteArray((MAX_CHARS * 3).toInt())
            var seek = firstBlock > 0
            val complete = readRanges(firstBlock) { range ->
                if (seek) {
                    body.channel.position(range.byteStart)
                    seek = false
                }
                input.readFully(buffer, 0, range.bytes)
                val text = buffer.decodeToString(endIndex = range.bytes, throwOnInvalidSequence = true)
                validate(text.length == range.chars)
                consume(range.start, text)
            }
            if (complete) validate(input.read() == -1)
        }
    }

    /** Explicit integrity check for storage management. Opening a book stays constant time. */
    internal suspend fun validateIndex() = withContext(Dispatchers.IO) {
        pages?.validate()
        readRanges(0) { true }
        Unit
    }

    private suspend fun readRanges(firstBlock: Int, consume: suspend (BlockRange) -> Boolean): Boolean {
        require(firstBlock in 0 until blockCount)
        validate(content.length() == byteCount && offsets.length() == (blockCount + 1L) * ENTRY_SIZE)
        val entries = offsets.inputStream()
        DataInputStream(entries.buffered()).use { index ->
            if (firstBlock > 0) entries.channel.position(firstBlock * ENTRY_SIZE)
            var start = index.readLong()
            var byteStart = index.readLong()
            if (firstBlock == 0) validate(start == 0L && byteStart == 0L)
            else validate(start in 1 until charCount && byteStart in 1 until byteCount)
            repeat(blockCount - firstBlock) {
                currentCoroutineContext().ensureActive()
                val end = index.readLong()
                val byteEnd = index.readLong()
                if (!consume(checkedRange(start, byteStart, end, byteEnd))) return false
                start = end
                byteStart = byteEnd
            }
            validate(start == charCount && byteStart == byteCount && index.read() == -1)
            return true
        }
    }

    private data class BlockRange(val start: Long, val byteStart: Long, val chars: Int, val bytes: Int)

    private fun RandomAccessFile.rangeAt(index: Int): BlockRange {
        seek(index * ENTRY_SIZE)
        return checkedRange(readLong(), readLong(), readLong(), readLong())
    }

    private fun checkedRange(start: Long, byteStart: Long, end: Long, byteEnd: Long): BlockRange {
        validate(start in 0 until charCount && end in (start + 1)..charCount)
        validate(byteStart in 0 until byteCount && byteEnd in (byteStart + 1)..byteCount)
        val chars = end - start
        val bytes = byteEnd - byteStart
        validate(chars <= MAX_CHARS && bytes in chars..chars * 3)
        return BlockRange(start, byteStart, chars.toInt(), bytes.toInt())
    }
}
