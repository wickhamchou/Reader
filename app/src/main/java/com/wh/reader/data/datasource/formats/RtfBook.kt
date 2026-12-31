package com.wh.reader.data.datasource.formats

import com.rtfparserkit.converter.text.AbstractTextConverter
import com.rtfparserkit.parser.RtfStreamSource
import com.rtfparserkit.rtf.Command
import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File

internal fun readRtf(source: File, out: BookWriter) {
    val bytes = source.inputStream().partBytes()
    if (bytes.size < 7 || String(bytes, 0, 5, Charsets.US_ASCII) != "{\\rtf") throw UnsupportedBookException()
    // The parser allocates binary destinations according to the declared byte count.
    for (i in 0 until bytes.size - 4) {
        if (bytes[i].toInt() != '\\'.code || bytes[i + 1].toInt() != 'b'.code ||
            bytes[i + 2].toInt() != 'i'.code || bytes[i + 3].toInt() != 'n'.code
        ) continue
        var length = 0
        var start = i + 4
        while (start < bytes.size && bytes[start].toInt() in '0'.code..'9'.code) {
            length = length * 10 + bytes[start++].toInt() - '0'.code
            if (length > bytes.size - start) throw UnsupportedBookException()
        }
    }
    try {
        RtfBody(out).convert(RtfStreamSource(bytes.inputStream()))
    } catch (e: RuntimeException) {
        throw UnsupportedBookException(e)
    }
}

/** The library handles code pages, Unicode escapes, formatting groups and hidden destinations. */
private class RtfBody(private val out: BookWriter) : AbstractTextConverter() {
    private val paragraph = StringBuilder()
    private var heading = false
    private var depth = 0
    private var pictureDepth = -1
    private var picture: ByteArray? = null

    override fun processExtractedText(text: String) {
        if (text == "\n") flush() else paragraph.append(text)
    }

    private fun flush() {
        if (paragraph.isNotBlank()) {
            val text = paragraph.toString()
            if (heading) out.chapter(text)
            out.text(text)
        }
        paragraph.clear()
        heading = false
    }

    override fun processCommand(command: Command, parameter: Int, hasParameter: Boolean, optional: Boolean) {
        when (command) {
            Command.pard -> heading = false
            Command.outlinelevelN -> heading = hasParameter && parameter in 0..8
            Command.page, Command.sect -> flush()
            Command.pngblip, Command.jpegblip -> pictureDepth = depth
            else -> Unit
        }
        super.processCommand(command, parameter, hasParameter, optional)
    }

    override fun processGroupStart() {
        if (++depth > 256) throw UnsupportedBookException()
        super.processGroupStart()
    }

    override fun processString(string: String) {
        if (depth != pictureDepth) return super.processString(string)
        val hex = string.filterNot { it.isWhitespace() }
        if (hex.isNotEmpty() && hex.length % 2 == 0 && hex.all { it.digitToIntOrNull(16) != null }) {
            picture = hex.hexToByteArray()
        }
    }

    override fun processBinaryBytes(data: ByteArray) {
        if (depth == pictureDepth) picture = data
    }

    override fun processGroupEnd() {
        if (depth == pictureDepth) {
            picture?.let {
                flush()
                out.image(it)
            }
            picture = null
            pictureDepth = -1
        }
        depth--
        super.processGroupEnd()
    }

    override fun processDocumentEnd() {
        if (depth != 0) throw UnsupportedBookException()
        flush()
    }
}
