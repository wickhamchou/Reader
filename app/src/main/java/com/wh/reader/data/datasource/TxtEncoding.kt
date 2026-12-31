package com.wh.reader.data.datasource

import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset

internal data class TxtEncoding(
    val name: String,
    val bomSize: Int = 0,
    val canRetryAsChinese: Boolean = false,
) {
    companion object {
        private const val SAMPLE_SIZE = 32 * 1024
        private val binaryHeaders = listOf(
            "%PDF-",
            "PK\u0003\u0004", "PK\u0005\u0006", "PK\u0007\u0008", // ZIP, empty ZIP, split ZIP
            "\u0089PNG\r\n\u001A\n",
            "\u00FF\u00D8\u00FF", // JPEG
        )

        fun detect(source: File, forced: String?): TxtEncoding {
            val size = source.length()
            val sample = ByteArray(minOf(SAMPLE_SIZE.toLong(), size).toInt())
            DataInputStream(source.inputStream()).use { it.readFully(sample) }
            if (sample.isEmpty()) throw EmptyTextException()
            val bom = when {
                sample.startsWith(0x00, 0x00, 0xFE, 0xFF) ||
                    sample.startsWith(0xFF, 0xFE, 0x00, 0x00) -> throw InvalidTextException()
                sample.startsWith(0xEF, 0xBB, 0xBF) -> TxtEncoding("UTF-8", 3)
                sample.startsWith(0xFF, 0xFE) -> TxtEncoding("UTF-16LE", 2)
                sample.startsWith(0xFE, 0xFF) -> TxtEncoding("UTF-16BE", 2)
                else -> null
            }
            // Compare raw signatures before honoring a manual encoding or a misleading .txt name.
            val start = bom?.bomSize ?: 0
            val header = String(sample, start, minOf(8, sample.size - start), Charsets.ISO_8859_1)
            if (binaryHeaders.any { header.startsWith(it) }) throw InvalidTextException()
            if (forced != null) {
                val name = when (val encoding = forced.uppercase()) {
                    "UTF-8", "UTF-16LE", "UTF-16BE" -> encoding
                    "GBK", "GB2312", "GB18030" -> "GB18030"
                    else -> throw InvalidTextException()
                }
                return TxtEncoding(name, bom?.bomSize ?: 0)
            }
            if (bom != null) return bom

            // BOM-less Chinese often has no zero bytes at all. Check both byte orders for
            // natural text. Never reinterpret an ASCII preface as pairs of CJK characters.
            if (size % 2L == 0L && sample.mayBeUtf16(atEof = size == sample.size.toLong())) {
                val le = sample.utf16Score(Charsets.UTF_16LE)
                val be = sample.utf16Score(Charsets.UTF_16BE)
                if (le > 0 || be > 0) return TxtEncoding(if (le >= be) "UTF-16LE" else "UTF-16BE")
            }
            return TxtEncoding("UTF-8", canRetryAsChinese = true)
        }

        private fun ByteArray.startsWith(vararg bytes: Int) =
            size >= bytes.size && bytes.indices.all { this[it] == bytes[it].toByte() }

        private fun ByteArray.mayBeUtf16(atEof: Boolean): Boolean {
            if (any { it >= 0 && it.toInt().toChar().isBinaryControl() }) return true
            if (count { it < 0 } * 12 < size) return false
            // At a sample boundary an incomplete trailing code point is not malformed input.
            // A literal U+FFFD inside valid UTF-8 is ordinary text, too.
            val result = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this), CharBuffer.allocate(size), atEof)
            if (!result.isError) return false
            // A GB18030 four-byte character can otherwise look exactly like two Han characters.
            for (i in 0..size - 4) {
                if (this[i] < 0 && this[i + 1].toInt() in 0x30..0x39 &&
                    this[i + 2] < 0 && this[i + 3].toInt() in 0x30..0x39
                ) return false
            }
            return true
        }

        private fun ByteArray.utf16Score(charset: Charset): Int {
            val text = String(this, charset)
            var score = 0
            var recognized = 0
            for (c in text) {
                when {
                    c.isBinaryControl() -> return 0
                    c in ' '..'~' || c.isWhitespace() -> score += 4
                    c in '\u2010'..'\u2027' || c in '\u3000'..'\u303F' ||
                        c in '\uFF01'..'\uFF60' -> score += 3
                    c in '\u4E00'..'\u9FFF' -> score += 1
                    c.isSurrogate() -> score += 2
                    else -> continue
                }
                recognized++
            }
            return if (recognized * 10 >= text.length * 9) score else 0
        }
    }
}

internal fun Char.isBinaryControl(): Boolean =
    isISOControl() && this != '\n' && this != '\r' && this != '\t' && this != '\u000C'
