package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.io.StringReader
import java.net.URI
import java.util.Base64
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

internal fun readOffice(file: File, format: BookFormat, out: BookWriter) {
    val word = format == BookFormat.Docx
    ZipFile(file).use { zip ->
        val reader = OfficeContent(zip, out, word)
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        fun parse(path: String, optional: Boolean = false) {
            val entry = zip.getEntry(path)
            if (optional && entry == null) return
            if (entry == null || entry.size !in 1L..128L * 1024 * 1024) throw UnsupportedBookException()
            zip.getInputStream(entry).use { factory.newSAXParser().parse(it, reader) }
        }
        if (word) {
            parse("word/_rels/document.xml.rels", optional = true)
            parse("word/styles.xml", optional = true)
            parse("word/document.xml")
        } else parse("content.xml")
    }
}

private fun Attributes.value(name: String): String {
    for (i in 0 until length) if (getLocalName(i) == name) return getValue(i)
    return ""
}

private val headingStyle = Regex("""(?i)(?:heading|标题|標題)[ _-]*[1-9]?""")
private val omitted = setOf("del", "moveFrom", "Fallback", "tracked-changes", "annotation", "table-of-content", "tabs")

/** SAX joins adjacent formatting runs without holding an entire word-processing XML tree.
 * Resolve package relationships locally; no external entities or linked files are loaded. */
private class OfficeContent(
    private val zip: ZipFile,
    private val out: BookWriter,
    private val word: Boolean,
) : DefaultHandler() {
    private val images = mutableMapOf<String, String>()
    private val headingIds = mutableSetOf<String>()
    private val line = StringBuilder()
    private var styleId = ""
    private var body = false
    private var skip = 0
    private var inParagraph = false
    private var textRun = false
    private var heading = false
    private var embedded: StringBuilder? = null

    override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

    override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
        if (skip > 0 || localName in omitted) {
            skip++
            return
        }
        val value = attributes.value("val")
        if (!body) {
            when (localName) {
                "Relationship" -> if (attributes.value("TargetMode") != "External" &&
                    attributes.value("Type").endsWith("/image")
                ) images[attributes.value("Id")] = attributes.value("Target")
                "style" -> styleId = attributes.value("styleId")
                "name" -> if (styleId.isNotEmpty() && headingStyle.matches(value)) headingIds.add(styleId)
                "outlineLvl" -> if (styleId.isNotEmpty() && (value.toIntOrNull() ?: -1) in 0..8) headingIds.add(styleId)
                "body" -> body = true
            }
            return
        }
        when (localName) {
            "p", "h" -> {
                flush()
                inParagraph = true
                heading = localName == "h"
            }
            "pStyle" -> heading = value in headingIds || headingStyle.matches(value)
            "outlineLvl" -> heading = (value.toIntOrNull() ?: -1) in 0..8
            "t" -> textRun = true
            "s" -> if (!word) repeat((attributes.value("c").toIntOrNull() ?: 1).coerceIn(1, 256)) { line.append(' ') }
            "tab" -> line.append('\t')
            "br", "cr", "line-break" -> flush()
            "blip" -> images[attributes.value("embed")]?.let(::picture)
            "imagedata" -> images[attributes.value("id")]?.let(::picture)
            "image" -> if (!word) picture(attributes.value("href"))
            "binary-data" -> if (!word) embedded = StringBuilder()
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (skip > 0 || !body) return
        val buffer = embedded ?: if (inParagraph && (!word || textRun)) line else return
        if (buffer.length + length > MAX_PART) throw UnsupportedBookException()
        buffer.append(ch, start, length)
    }

    override fun endElement(uri: String, localName: String, qName: String) {
        if (skip > 0) {
            skip--
            return
        }
        when (localName) {
            "style" -> styleId = ""
            "body" -> body = false
            "t" -> textRun = false
            "p", "h" -> {
                flush()
                inParagraph = false
            }
            "binary-data" -> embedded?.let {
                embedded = null
                flush()
                out.image(Base64.getMimeDecoder().decode(it.toString()))
            }
        }
    }

    private fun picture(target: String) {
        if (target.isBlank()) return
        val base = if (word) "/word/document.xml" else "/content.xml"
        val uri = runCatching { URI(base).resolve(target.replace(" ", "%20")) }.getOrNull() ?: return
        if (uri.isAbsolute || uri.authority != null) return
        val entry = zip.getEntry(uri.path.trimStart('/')) ?: return
        if (entry.isDirectory || entry.size !in 1L..MAX_PART.toLong()) return
        flush()
        zip.getInputStream(entry).use { out.image(it) }
    }

    private fun flush() {
        if (line.isNotBlank()) {
            val text = line.toString()
            if (heading) out.chapter(text)
            out.text(text)
            heading = false
        }
        line.clear()
    }
}
