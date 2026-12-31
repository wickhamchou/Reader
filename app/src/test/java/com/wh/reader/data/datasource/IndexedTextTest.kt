package com.wh.reader.data.datasource

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IndexedTextTest {
    @get:Rule val folder = TemporaryFolder()

    private val content get() = File(folder.root, "content.txt")
    private val offsets get() = File(folder.root, "index.bin")

    private suspend fun open(text: String): IndexedText {
        val source = File(folder.root, "source.txt").apply { writeText(text) }
        val normalized = TxtNormalizer.normalize(source, content, offsets)
        return IndexedText.open(folder.root, normalized.charCount)
    }

    @Test
    fun randomAccessTracksParagraphAndSurrogateBoundaries() = runBlocking {
        val first = "月".repeat(4095) + "\n"
        val second = "星".repeat(8191) + "🌙"
        val third = "下半段\n尾声"
        val book = open(first + second + third)
        val split = (first.length + second.length).toLong()
        assertEquals(3, book.blockCount)
        assertEquals(TextBlock(2, split, third, true), book.read(2))
        assertEquals(TextBlock(0, 0, first, false), book.read(0))
        assertEquals(TextBlock(1, first.length.toLong(), second, false), book.read(1))
        assertEquals(0, book.blockAt(-1))
        assertEquals(0, book.blockAt(first.length - 1L))
        assertEquals(1, book.blockAt(first.length.toLong()))
        assertEquals(1, book.blockAt(split - 1))
        assertEquals(2, book.blockAt(split))
        assertEquals(2, book.blockAt(book.charCount))
        assertEquals(2, book.blockAt(Long.MAX_VALUE))
        assertTrue(runCatching { book.read(book.blockCount) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun chapterListSkipsOversizedLinesAndRecognizesAnUnterminatedLastHeading() = runBlocking {
        val titles = listOf("序章", "第一章 初见", "第１２回　远行", "CHAPTER IV: Night", "Epilogue")
        val text = "序章\n　　第一章 初见\n这是第一章的故事。\n" +
            "第八章".plus("假".repeat(20_000)) + "\n第１２回　远行\n" +
            "Chapter headings are not prose titles.\nCHAPTER IV: Night\n\nEpilogue"
        val book = open(text)
        assertEquals(titles.map { Chapter(it, text.indexOf(it).toLong()) }, book.chapters().last())
        assertTrue(open("只有正文，一行也没有分章。").chapters().last().isEmpty())
    }

    @Test
    fun mixedChapterFormatsRetainTraditionalTitlesAndRejectProseAndAdjacentDuplicates() = runBlocking {
        val titles = listOf(
            "正文 第一章 转身", "【第貳話】離開", "第三折 错身", "第四節 夜雨",
            "Section 5: Return", "EPISODE VI", "Глава 7", "第八章：", "第九章 归途。", "Chapter Eleven: Rain", "後記",
        )
        val text = titles.joinToString("\n") { "　$it\n$it\n第一回合打平\n第一节课开始\n第二集合并\n第六章里介绍了它。" }
        assertEquals(titles.map { Chapter(it, text.indexOf(it).toLong()) }, open(text).chapters().last())
    }

    @Test
    fun inferredChaptersRequireRepeatedMarkersWithInterveningBodyText() = runBlocking {
        for (labels in listOf(
            listOf("1. 海风", "2. 渡口", "3. 夜航"),
            listOf("一", "二", "三"),
            listOf("【海风】", "【渡口】", "【夜航】"),
        )) {
            val text = "序章\n" + labels.joinToString("\n") { "$it\n🌉 这里是正文。" } + "\n尾声"
            assertEquals(listOf("序章") + labels + "尾声", open(text).chapters().last().map { it.title })
        }
        assertTrue(open("采购清单\n1. 蔬菜\n2. 肉类\n3. 调料\n4. 茶叶").chapters().last().isEmpty())
    }

    @Test
    fun customRuleIsPreviewableBeforeCommitAndCanRestoreEmbeddedToc() = runBlocking {
        val text = "第一章 开始\n🌉\n　地点：河边\n地点：桥下。\n地点：山重水复疑无路\n地点：码头"
        val document = open(text)
        val last = text.indexOf("地点：码头").toLong()
        val embedded = listOf(Chapter("起点", 0), Chapter("终点", last))
        writeBookChapters(folder.root, embedded.reversed() + Chapter("重复锚点", last))
        val custom = ChapterRule("^地点：", maxLength = 6, excludedEndings = "。")
        val expected = listOf(Chapter("地点：河边", text.indexOf("地点：河边").toLong()), Chapter("地点：码头", last))
        assertEquals(expected, document.scanChapters(custom).last())
        assertEquals(embedded, document.chapters().last())
        document.saveChapterRule(custom)
        val reopened = IndexedText.open(folder.root, document.charCount)
        assertEquals(expected, reopened.chapters().last())
        reopened.saveChapterRule(null)
        assertEquals(embedded, reopened.chapters().last())
        File(folder.root, "chapters.bin").writeBytes(byteArrayOf(0, 0, 0, 2))
        assertEquals(listOf(Chapter("第一章 开始", 0)), reopened.chapters().last())
        assertTrue(runCatching { ChapterRule("[") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun matchesAcrossBlocksWithWholeCodePointsOnBothSidesOfTheSnippet() = runBlocking {
        val left = "🌳" + "前".repeat(27)
        val right = "后".repeat(27) + "🌊"
        val match = "AbCD山🌙"
        val text = "甲".repeat(8159) + left + match + right + "乙"
        val book = open(text)
        val page = book.search("abcd山🌙").last()
        assertTrue(page.complete)
        assertEquals(1L, page.total)
        val hit = page.hits.single()
        assertEquals(text.indexOf(match).toLong(), hit.position)
        assertEquals(left + match + right, hit.context)
        assertEquals(match, hit.context.substring(hit.highlightStart, hit.highlightEnd))
        assertEquals(0, book.blockAt(hit.position))
        assertEquals(1, book.blockAt(hit.position + match.length - 1))
    }

    @Test
    fun matchAtEndOfBlockGetsContextFromNextBlockAndNoDuplicate() = runBlocking {
        val text = "前".repeat(8189) + "SEA" + "后".repeat(50) + "sEa"
        val page = open(text).search("sea").last()
        assertEquals(2L, page.total)
        assertEquals(listOf(8189L, text.length - 3L), page.hits.map { it.position })
        assertTrue(page.hits.first().context.endsWith("后".repeat(28)))
        assertTrue(page.hits.last().context.endsWith("sEa"))
    }

    @Test
    fun searchCountsBeyondOnePageWithoutEvictingReadingBlocks() = runBlocking {
        val line = "第十章 海上\nAAAAA\n"
        val book = open(line.repeat(12_000))
        val visible = book.read(0)
        val page = book.search("aa", offset = 23_997, limit = 2).last()
        assertEquals(24_000L, page.total)
        val last = 11_999L * line.length + line.indexOf('A')
        assertEquals(listOf(last - line.length + 2, last), page.hits.map { it.position })
        assertEquals(10_000, book.chapters().last().size)
        assertSame(visible, book.read(0))
        assertEquals(SearchPage(0, emptyList(), true), book.search(" ").last())
    }

    @Test
    fun repeatedSearchPagesKeepNonOverlappingBoundariesAndContext() = runBlocking {
        // A match can span blocks and be its own prefix. Restarting at a block boundary
        // instead of a known hit changes every subsequent result for a run of 'a'.
        val text = "海🌙" + "a".repeat(99_999) + "🌙" + "甲".repeat(24_000) + "尾声"
        val book = open(text)
        val first = book.search("aaa", limit = 1).last()
        assertEquals(33_333L, first.total)
        for (offset in listOf(29_000, 6_000, 10_926, 33_330, 33_334, 0)) {
            val page = book.search("aaa", offset, limit = 7).last()
            assertTrue(page.complete)
            assertEquals(first.total, page.total)
            val positions = (offset until minOf(33_333, offset + 7)).map { 3 + it * 3L }
            assertEquals(positions, page.hits.map { it.position })
            page.hits.forEach { hit ->
                val start = hit.position.toInt()
                val left = (start - 28).coerceAtLeast(0)
                assertEquals(text.substring(left, start + 31), hit.context)
                assertEquals("aaa", hit.context.substring(hit.highlightStart, hit.highlightEnd))
            }
        }
        assertEquals(text.lastIndexOf("尾声").toLong(), book.search("尾声").last().hits.single().position)
        assertEquals(1L, book.search("尾声", 1).last().total)
        assertEquals(first, book.search("aaa", limit = 1).last())
    }

    @Test
    fun reusedSearchCanStartAtASparseHitAcrossBlocksAndSurrogates() = runBlocking {
        val text = "序🌟sea" + "中".repeat(4 * 8192 - 37) + "🌙" + "好".repeat(27) + "sEa" + "后".repeat(58)
        val book = open(text)
        val all = book.search("sea").last()
        assertEquals(2L, all.total)
        assertEquals(all.hits.takeLast(1), book.search("sea", 1, 1).last().hits)
        assertEquals(all.hits.take(1), book.search("sea", 0, 1).last().hits)
    }

    @Test
    fun cancelledScanStopsBetweenBlocksAndLeavesRandomAccessUsable() = runBlocking {
        val book = open("山".repeat(80_000))
        var visited = 0
        val job = launch(Dispatchers.IO) {
            book.scan { _, _ ->
                visited++
                cancel()
                true
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(1, visited)
        assertFalse(book.read(0).continuesPrevious)
    }

    @Test
    fun rejectsCorruptOffsetsInvalidUtf8AndTruncatedFiles() = runBlocking {
        val text = "正文".repeat(10_000)
        val book = open(text)
        book.validateIndex()
        expectIoError { IndexedText.open(folder.root, book.charCount - 1) }
        RandomAccessFile(offsets, "rw").use {
            it.seek(24)
            it.writeLong(Long.MAX_VALUE)
        }
        expectIoError { IndexedText.open(folder.root, book.charCount).validateIndex() }
        expectIoError { book.read(0) }
        expectIoError { book.blockAt(0) }
        expectIoError { book.search("正文").last() }
        val fresh = open(text)
        RandomAccessFile(content, "rw").use { it.write(0xFF) }
        expectIoError { fresh.read(0) }
        RandomAccessFile(content, "rw").use { it.setLength(1) }
        expectIoError { IndexedText.open(folder.root, book.charCount) }
    }

    private suspend fun expectIoError(action: suspend () -> Unit) {
        try {
            action()
            fail("Invalid data was accepted")
        } catch (_: IOException) {
            // Expected for invalid offset pairs, malformed UTF-8 or inconsistent EOF.
        }
    }
}
