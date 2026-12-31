package com.wh.reader.data.datasource

import java.io.DataInputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TxtNormalizerTest {
    @get:Rule val folder = TemporaryFolder()

    private val source get() = File(folder.root, "source")
    private val output get() = File(folder.root, "normalized.txt")
    private val index get() = File(folder.root, "offsets")

    private fun normalize(bytes: ByteArray, forced: String? = null): NormalizedText = runBlocking {
        source.writeBytes(bytes)
        TxtNormalizer.normalize(source, output, index, forced)
    }

    @Test
    fun stripsBomAndNormalizesMixedLineBreaks() {
        val original = "\uFEFF  第一章\r\n月亮🌙\r海面\n"
        val expected = "  第一章\n月亮🌙\n海面\n"
        for (name in listOf("UTF-8", "UTF-16LE", "UTF-16BE")) {
            val result = normalize(original.toByteArray(Charset.forName(name)))
            assertEquals(name, result.encoding)
            assertEquals(expected, output.readText())
            assertEquals(expected.length.toLong(), result.charCount)
            assertEquals(expected.trim(), result.preview)
        }
    }

    @Test
    fun detectsBomlessChineseAndEnglishInBothByteOrders() {
        val samples = listOf("天地玄黄宇宙洪荒", "中文测试", "Chapter 1\nAt sea.", "第一章：“月光🌙”\n")
        for (text in samples) {
            for (name in listOf("UTF-16LE", "UTF-16BE")) {
                assertEquals(name, normalize(text.toByteArray(Charset.forName(name))).encoding)
                assertEquals(text, output.readText())
            }
        }
    }

    @Test
    fun validUtf8SurvivesSplitSampleAndLiteralReplacementCharacters() {
        // Paired ASCII letters also score as Han under UTF-16, so UTF-8 must win when valid.
        val prefix = "thequickbrownfox".repeat(1861)
        val samples = listOf(
            prefix + "中".repeat(1002), // The 32 KiB sample ends one byte into a character.
            prefix + "中".repeat(989) + '\uFFFD',
        )
        for (text in samples) {
            assertEquals("UTF-8", normalize(text.toByteArray()).encoding)
            assertEquals(text, output.readText())
        }
    }

    @Test
    fun renamedBinaryDocumentsAreRejectedEvenWithForcedEncoding() {
        val samples = listOf(
            "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF\n",
            "\uFEFF%PDF-1.7\n",
            "PK\u0003\u0004" + "a".repeat(100),
            "PK\u0005\u0006" + "a".repeat(100),
            "PK\u0007\u0008" + "a".repeat(100),
        )
        for (text in samples) {
            for (forced in listOf(null, "UTF-8", "UTF-16LE")) {
                assertThrows(InvalidTextException::class.java) { normalize(text.toByteArray(), forced) }
            }
        }
    }

    @Test
    fun decodesLegacyChineseIncludingFourByteCharacters() {
        val cases = listOf(
            "GB2312" to "第一章 风起\n春眠不觉晓，处处闻啼鸟。",
            "GBK" to "繁體中文與簡體中文",
            "GB18030" to "书中𠀀与🌙",
            "GB18030" to "𠀀",
        )
        for ((name, text) in cases) {
            assertEquals("GB18030", normalize(text.toByteArray(Charset.forName(name))).encoding)
            assertEquals(text, output.readText())
        }
    }

    @Test
    fun retriesAfterAsciiPrefaceAndOverwritesPartialUtf8OutputAndIndex() {
        val text = "thequickbrownfox".repeat(4096) + "第壹章\n風吹過山谷"
        val gbk = text.toByteArray(Charset.forName("GBK"))
        assertEquals("GB18030", normalize(gbk).encoding)
        assertEquals(text, output.readText())
        verifyIndex(text)
        assertThrows(InvalidTextException::class.java) { normalize(gbk, "UTF-8") }
    }

    @Test
    fun forcedEncodingResolvesAmbiguousAsciiBytes() {
        val bytes = "你好".toByteArray(Charsets.UTF_16BE)
        assertEquals("UTF-16BE", normalize(bytes, "UTF-16BE").encoding)
        assertEquals("你好", output.readText())
        assertThrows(InvalidTextException::class.java) { normalize(bytes, "not-an-encoding") }
    }

    @Test
    fun longLinesSurrogatesAndCrLfCanCrossReadAndIndexBoundaries() {
        val body = "甲".repeat(159) + "🌙" + "乙".repeat(8191 - 161) + "🌙" +
            "丙".repeat(8190) + "\r\n" + "无换行𠀀".repeat(100_000)
        val normalized = body.replace("\r\n", "\n")
        val result = normalize(body.toByteArray())
        assertEquals(normalized.length.toLong(), result.charCount)
        assertEquals("甲".repeat(159) + "🌙", result.preview)
        assertEquals(normalized, output.readText())
        verifyIndex(normalized)
    }

    private fun verifyIndex(expected: String) {
        val bytes = output.readBytes()
        var chars = 0
        var start = 0
        DataInputStream(index.inputStream()).use { data ->
            assertEquals(0L, data.readLong())
            assertEquals(0L, data.readLong())
            while (start < bytes.size) {
                val nextChars = data.readLong().toInt()
                val end = data.readLong().toInt()
                assertTrue(nextChars - chars in 1..8193)
                assertTrue(end in (start + 1)..bytes.size)
                val decoded = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, start, end - start))
                assertEquals(expected.substring(chars, nextChars), decoded.toString())
                chars = nextChars
                start = end
            }
            assertEquals(-1, data.read())
        }
        assertEquals(expected.length, chars)
    }

    @Test
    fun distinguishesEmptyBinaryTruncatedAndMissingFiles() {
        for (text in listOf("", "\uFEFF", " \t\r\n　".repeat(5000))) {
            assertThrows(EmptyTextException::class.java) { normalize(text.toByteArray()) }
        }
        val malformed = listOf(
            byteArrayOf(0, 1, 2, 3, 4, 5),
            byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 0),
            byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41),
            "\uFEFF中文".toByteArray() + byteArrayOf(0xF0.toByte()),
            "first line\n".toByteArray() + ByteArray(5),
        )
        for (bytes in malformed) {
            assertThrows(InvalidTextException::class.java) { normalize(bytes) }
        }
        assertThrows(FileNotFoundException::class.java) {
            runBlocking { TxtNormalizer.normalize(File(folder.root, "gone"), output, index) }
        }
    }

    @Test
    fun cancelledImportDoesNotCreateCommittedData() {
        source.writeText("摘要")
        assertThrows(CancellationException::class.java) {
            runBlocking {
                coroutineScope {
                    cancel()
                    TxtNormalizer.normalize(source, output, index)
                }
            }
        }
        assertFalse(output.exists())
        assertFalse(index.exists())
    }
}
