package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.TxtEncoding
import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.Base64
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

internal const val MAX_PART = 16 * 1024 * 1024

internal fun InputStream.partBytes(): ByteArray = use {
    val bytes = it.readNBytes(MAX_PART + 1)
    if (bytes.size > MAX_PART) throw UnsupportedBookException()
    bytes
}

internal fun detectEncoding(file: File, specified: String?): String {
    val setting = TxtEncoding.detect(file, specified?.takeIf { it.startsWith("UTF") || it.startsWith("GB") })
    if (!setting.canRetryAsChinese) return setting.name
    val sample = file.inputStream().use { it.readNBytes(65536) }
    return decodeCharset(sample).name()
}

private val charsetLabel = Regex("""(?i)(?:charset|encoding)\s*=\s*["']?([\w.-]+)""")

private fun decodeCharset(bytes: ByteArray, header: String = ""): Charset {
    val declaration = header + "\n" + String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
    charsetLabel.find(declaration)?.groupValues?.get(1)?.let { name ->
        runCatching { charset(name) }.getOrNull()?.let { return it }
    }
    if (bytes.size >= 2) {
        if (bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte()) return Charsets.UTF_16LE
        if (bytes[1] == (-1).toByte() && bytes[0] == (-2).toByte()) return Charsets.UTF_16BE
    }
    return if (bytes.toString(Charsets.UTF_8).dropLast(1).contains('\uFFFD')) charset("GB18030") else Charsets.UTF_8
}

internal fun ByteArray.decodeMarkup(header: String = "") = String(this, decodeCharset(this, header)).removePrefix("\uFEFF")

internal fun String.decodePath(): String = runCatching {
    URLDecoder.decode(replace("+", "%2B"), "UTF-8")
}.getOrDefault(this)

internal fun readWeb(file: File, format: BookFormat, out: BookWriter, encoding: String?) {
    val bytes = file.inputStream().partBytes()
    if (format == BookFormat.Mht || format == BookFormat.Mhtml) {
        readMime(bytes, out)
        return
    }
    val text = String(bytes, charset(detectEncoding(file, encoding))).removePrefix("\uFEFF")
    val html = if (format == BookFormat.Markdown) {
        HtmlRenderer.builder().build().render(Parser.builder().build().parse(text))
    } else text
    renderHtml(html, out)
}

internal fun renderHtml(html: String, out: BookWriter, image: (String) -> ByteArray? = { null }) =
    renderMarkup(Jsoup.parse(html).body(), out, emptyMap(), true, image)

private val headings = setOf("h1", "h2", "h3", "h4", "h5", "h6")
private val hidden = setOf("head", "style", "script", "template", "noscript", "rt", "rp", "binary")

/** Render only local content. No script execution, external requests or reading neighbouring files. */
internal fun renderMarkup(
    root: Element, out: BookWriter, anchors: Map<String, String>, detectHeadings: Boolean,
    image: (String) -> ByteArray?,
) {
    val line = StringBuilder()
    fun flush() {
        if (line.isNotBlank()) out.text(line.toString().trim())
        line.clear()
    }
    fun visit(node: Node, depth: Int) {
        if (depth > 160) throw UnsupportedBookException()
        when (node) {
            is TextNode -> line.append(node.text())
            is Element -> {
                val tag = node.normalName().substringAfter(':')
                if (tag in hidden || node.hasAttr("hidden")) return
                val block = node.isBlock || tag in listOf("br", "section", "subtitle", "v", "title")
                val label = anchors[node.id().ifBlank { node.attr("name") }]
                if (block || label != null) flush()
                if (label != null) out.chapter(label)
                else if (detectHeadings && (tag in headings || tag == "title")) out.chapter(node.text())
                when (tag) {
                    "image", "img" -> {
                        val ref = sequenceOf("src", "href", "xlink:href", "l:href", "recindex")
                            .map(node::attr).firstOrNull { it.isNotBlank() }.orEmpty()
                        val data = if (ref.startsWith("data:image/") && ref.contains(";base64,")) {
                            runCatching { Base64.getMimeDecoder().decode(ref.substringAfter(',')) }.getOrNull()
                        } else image(ref)
                        if (data != null && data.isNotEmpty()) {
                            flush()
                            out.image(data)
                        } else line.append(node.attr("alt"))
                    }
                    "pre" -> line.append(node.wholeText())
                    else -> {
                        if (tag == "li") line.append("• ")
                        for (i in 0 until node.childNodeSize()) visit(node.childNode(i), depth + 1)
                    }
                }
                if (block) flush()
            }
        }
    }
    visit(root, 0)
    flush()
}

