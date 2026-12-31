package com.wh.reader.data.datasource

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

data class Chapter(val title: String, val position: Long)

data class SearchPage(val total: Long, val hits: List<SearchHit>, val complete: Boolean)

data class SearchHit(
    val position: Long,
    val context: String,
    val highlightStart: Int,
    val highlightEnd: Int,
)

private const val UPDATE_INTERVAL_NS = 125_000_000L
private const val CONTEXT = 28

internal fun IndexedText.scanChapters(rule: ChapterRule?): Flow<List<Chapter>> = flow {
    if (rule == null) {
        readBookChapters(directory, charCount)?.let {
            emit(it)
            return@flow
        }
    }
    val titles = ChapterTitles(rule)
    val chapters = titles.chapters
    // Leave room for indentation; a custom length limit applies to the trimmed title.
    val limit = if (rule == null) MAX_TITLE else ChapterRule.MAX_LENGTH + 32
    val line = StringBuilder(limit)
    var lineStart = 0L
    var tooLong = false
    var lastUpdate = System.nanoTime()
    var published = 0
    scan { start, text ->
        var from = 0
        while (from < text.length && chapters.size < MAX_CHAPTERS) {
            val newline = text.indexOf('\n', from)
            val end = if (newline < 0) text.length else newline
            if (line.length + end - from > limit) tooLong = true
            if (!tooLong) line.append(text, from, end)
            if (newline >= 0 || start + end == charCount) {
                titles.accept(line, lineStart, tooLong)
                line.clear()
                lineStart = start + end + 1
                tooLong = false
            }
            from = end + 1
        }
        if (chapters.size != published && System.nanoTime() - lastUpdate >= UPDATE_INTERVAL_NS) {
            emit(chapters.toList())
            published = chapters.size
            lastUpdate = System.nanoTime()
        }
        chapters.size < MAX_CHAPTERS
    }
    val result = titles.result()
    if (published == 0 || result.size != published) emit(result)
}.flowOn(Dispatchers.IO).conflate()

/**
 * At most 4096 pairs (64 KiB) for the last completed query. Sample actual match starts,
 * not arbitrary block boundaries: KMP can restart there even with overlapping prefixes.
 */
internal class MatchIndex(val query: String, charCount: Long) {
    private val spacing = maxOf(8192L, (charCount + 4095) / 4096)
    private val ordinals = LongArray(((charCount + spacing - 1) / spacing).toInt())
    private val positions = LongArray(ordinals.size)
    private var count = 0
    private var next = 0L
    var total = 0L
        private set

    fun add(position: Long) {
        if (position >= next) {
            ordinals[count] = total
            positions[count++] = position
            next = position + spacing
        }
        total++
    }

    fun before(offset: Int): Int {
        val index = ordinals.binarySearch(offset.toLong(), toIndex = count)
        return if (index >= 0) index else -index - 2
    }

    fun ordinal(index: Int) = ordinals[index]
    fun position(index: Int) = positions[index]
}

/** Count all non-overlapping hits once; subsequent pages read only from the nearest sample. */
internal fun IndexedText.scanMatches(query: String, offset: Int, limit: Int): Flow<SearchPage> = flow {
    require(offset >= 0 && limit in 1..500 && query.length <= 4096)
    if (query.isBlank() || query.length > charCount) {
        emit(SearchPage(0, emptyList(), complete = true))
        return@flow
    }
    val previous = lastSearch?.takeIf { it.query == query }
    if (previous != null && offset >= previous.total) {
        emit(SearchPage(previous.total, emptyList(), complete = true))
        return@flow
    }
    val sample = previous?.before(offset) ?: 0
    val resume = previous?.position(sample) ?: 0L
    val fromBlock = if (resume <= CONTEXT) 0 else blockAt(resume - CONTEXT - 1)
    val building = if (previous == null) MatchIndex(query, charCount) else null
    val matcher = LiteralMatcher(query)
    val hits = mutableListOf<SearchHit>()
    val pending = ArrayDeque<Long>()
    var total = previous?.ordinal(sample) ?: 0L
    var tail = ""
    var lastUpdate = System.nanoTime()
    scan(fromBlock) { start, text ->
        val first = (resume - start).coerceAtLeast(0L).toInt()
        for (i in first until text.length) {
            if (matcher.accept(text[i])) {
                val position = start + i + 1 - query.length
                building?.add(position)
                if (total >= offset && hits.size + pending.size < limit) {
                    pending.addLast(position)
                }
                total++
            }
        }
        // Wait for right-hand context at a block boundary. Retain enough left context for a
        // match that started in the previous block and one extra unit for a surrogate pair.
        val end = start + text.length
        if (pending.isNotEmpty()) {
            val window = tail + text
            val base = start - tail.length
            while (pending.isNotEmpty()) {
                if (end < charCount && pending.first() + query.length + CONTEXT > end) break
                hits += snippet(window, base, pending.removeFirst(), query.length)
            }
        }
        if (hits.size < limit) {
            val keep = query.length + 2 * CONTEXT + 1
            tail = if (text.length >= keep) text.takeLast(keep) else (tail + text).takeLast(keep)
        }
        if (System.nanoTime() - lastUpdate >= UPDATE_INTERVAL_NS) {
            emit(SearchPage(previous?.total ?: total, hits.toList(), complete = false))
            lastUpdate = System.nanoTime()
        }
        previous == null || (hits.size < limit && hits.size.toLong() + offset < previous.total)
    }
    if (building != null) lastSearch = building
    emit(SearchPage(previous?.total ?: total, hits.toList(), complete = true))
}.flowOn(Dispatchers.IO).conflate()

private fun snippet(window: String, base: Long, position: Long, length: Int): SearchHit {
    val match = (position - base).toInt()
    var left = (match - CONTEXT).coerceAtLeast(0)
    var right = (match + length + CONTEXT).coerceAtMost(window.length)
    if (left > 0 && window[left].isLowSurrogate()) left--
    if (right < window.length && window[right].isLowSurrogate()) right++
    return SearchHit(position, window.substring(left, right), match - left, match - left + length)
}

/** KMP keeps a partial match across reads without rescanning long, repeated prefixes. */
private class LiteralMatcher(private val query: String) {
    private val prefix = IntArray(query.length)
    // An all-Han keyword needs no Unicode case conversion on each character of a novel.
    private val ignoreCase = query.any { it !in '\u4E00'..'\u9FFF' }
    private var matched = 0

    init {
        for (i in 1 until query.length) prefix[i] = advance(prefix[i - 1], query[i])
    }

    fun accept(c: Char): Boolean {
        matched = advance(matched, c)
        if (matched != query.length) return false
        matched = 0
        return true
    }

    private fun advance(from: Int, c: Char): Int {
        var n = from
        while (!query[n].equals(c, ignoreCase)) {
            if (n == 0) return 0
            n = prefix[n - 1]
        }
        return n + 1
    }
}
