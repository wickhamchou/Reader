package com.wh.reader.data.datasource

import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class NormalizedText(val encoding: String, val charCount: Long, val preview: String)

class EmptyTextException : IOException("Empty text")
class InvalidTextException(cause: Throwable? = null) : IOException("Invalid text or encoding", cause)

object TxtNormalizer {
    private const val PREVIEW_SIZE = 160
    private const val MIN_BLOCK = 4 * 1024
    private const val MAX_BLOCK = 8 * 1024

    /**
     * Writes BOM-free UTF-8 with LF endings. The caller owns both temporary files and commits
     * them only on success. The index is a sequence of big-endian (UTF-16 offset, UTF-8 byte
     * offset) Long pairs, starting at (0, 0) and ending at EOF. Adjacent entries delimit one
     * independently decodable block. Prefer paragraph boundaries, but also bound very long lines.
     */
    suspend fun normalize(
        source: File,
        output: File,
        index: File,
        forcedEncoding: String? = null,
    ): NormalizedText = withContext(Dispatchers.IO) {
        val encoding = TxtEncoding.detect(source, forcedEncoding)
        try {
            convert(source, output, index, encoding)
        } catch (e: CharacterCodingException) {
            // A long ASCII preface can hide the first non-UTF-8 byte beyond the sample.
            if (!encoding.canRetryAsChinese) throw InvalidTextException(e)
            try {
                convert(source, output, index, TxtEncoding("GB18030"))
            } catch (badChinese: CharacterCodingException) {
                throw InvalidTextException(badChinese)
            }
        }
    }

    private suspend fun convert(
        source: File,
        output: File,
        index: File,
        encoding: TxtEncoding,
    ): NormalizedText {
        // A decoder (rather than the Charset constructor) reports malformed input instead of
        // silently replacing it. InputStreamReader retains incomplete byte sequences across reads.
        val decoder = Charset.forName(encoding.name).newDecoder()
        val preview = StringBuilder(PREVIEW_SIZE + 1)
        var previewChars = 0
        val block = StringBuilder(MAX_BLOCK + 1)
        val buffer = CharArray(MAX_BLOCK)
        var charCount = 0L
        var byteCount = 0L
        var afterCr = false

        source.inputStream().use { input ->
            repeat(encoding.bomSize) { input.read() }
            val reader = InputStreamReader(input, decoder)
            output.outputStream().buffered().use { text ->
                DataOutputStream(index.outputStream().buffered()).use { offsets ->
                    fun finishBlock() {
                        val bytes = block.toString().toByteArray(Charsets.UTF_8)
                        text.write(bytes)
                        charCount += block.length
                        byteCount += bytes.size
                        offsets.writeLong(charCount)
                        offsets.writeLong(byteCount)
                        block.clear()
                    }

                    offsets.writeLong(0L)
                    offsets.writeLong(0L)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = reader.read(buffer)
                        if (size < 0) break
                        for (i in 0 until size) {
                            val raw = buffer[i]
                            val skipLf = afterCr && raw == '\n'
                            afterCr = raw == '\r'
                            if (skipLf) continue
                            val c = if (afterCr) '\n' else raw
                            if (c.isBinaryControl()) throw InvalidTextException()
                            if (previewChars < PREVIEW_SIZE && (preview.isNotEmpty() || c.isVisible())) {
                                preview.append(c)
                                if (!c.isHighSurrogate()) previewChars++
                            }
                            block.append(c)
                            if ((c == '\n' && block.length >= MIN_BLOCK) ||
                                (block.length >= MAX_BLOCK && !c.isHighSurrogate())
                            ) {
                                finishBlock()
                            }
                        }
                    }
                    if (preview.isEmpty()) throw EmptyTextException()
                    if (block.isNotEmpty()) finishBlock()
                }
            }
        }
        return NormalizedText(encoding.name, charCount, preview.toString().trimEnd())
    }

    private fun Char.isVisible() = !isWhitespace() && this != '\uFEFF' && this != '\u200B'
}
