package com.wh.reader.feature.reader

import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.TextBlock
import com.wh.reader.data.datasource.isChapterTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class Passage(
    val block: Int,
    val start: Long,
    val text: String,
    val indent: Boolean,
    val paragraphEnd: Boolean,
) {
    val heading = indent && isChapterTitle(text)
}

internal data class ReadingWindow(
    val passages: List<Passage>,
    val lastBlock: Boolean,
) {
    fun contains(position: Long): Boolean {
        val last = passages.last()
        val end = last.start + last.text.length + if (last.paragraphEnd) 1 else 0
        return position >= passages.first().start && position < end
    }

    fun indexAt(position: Long): Int {
        val index = passages.binarySearchBy(position) { it.start }
        return if (index >= 0) index else (-index - 2).coerceAtLeast(0)
    }

    // Rebasing the list cancels an active fling. Wait for idle while the current
    // block is surrounded by buffered text, but refill before either edge runs out.
    fun needsRefill(block: Int, scrolling: Boolean): Boolean {
        val first = passages.first().block
        if (first == 0 && lastBlock) return false
        return !scrolling || (first > 0 && block == first) ||
            (!lastBlock && block == passages.last().block)
    }
}

/** Keep two blocks on either side. Keys are absolute offsets so prepending won't move the page. */
internal class WindowLoader(private val document: IndexedText) {
    private val mutex = Mutex()
    private var previous = emptyMap<Int, List<Passage>>()

    suspend fun load(center: Int): ReadingWindow = withContext(Dispatchers.Default) {
        mutex.withLock {
            val first = maxOf(0, center - 2)
            val last = minOf(center.toLong() + 2, document.blockCount - 1L).toInt()
            val blocks = (first..last).associateWith { index ->
                previous[index] ?: document.read(index).splitForLayout()
            }
            previous = blocks
            ReadingWindow(blocks.values.flatten(), last == document.blockCount - 1)
        }
    }
}

// Bound a single layout even when a whole novel was exported without line breaks.
internal fun TextBlock.splitForLayout(): List<Passage> = buildList {
    var from = 0
    while (from < text.length) {
        val newline = text.indexOf('\n', from).let { if (it < 0) text.length else it }
        do {
            var until = minOf(newline, from + 1024)
            if (until < newline && text[until].isLowSurrogate()) until--
            val beginning = if (from == 0) !continuesPrevious else text[from - 1] == '\n'
            add(
                Passage(
                    block = index,
                    start = start + from,
                    text = text.substring(from, until),
                    indent = beginning,
                    paragraphEnd = until == newline && newline < text.length,
                ),
            )
            from = until
        } while (from < newline)
        from++
    }
}
