package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.util.Base64
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

internal suspend fun readStructured(file: File, type: BookFormat, out: BookWriter) {
    when (type) {
        BookFormat.Fb2 -> readFictionBook(file.inputStream().partBytes(), out)
        BookFormat.Fb2Zip -> ZipFile(file).use { zip ->
            val item = zip.entries().asSequence().firstOrNull { it.name.endsWith(".fb2", true) }
                ?: throw UnsupportedBookException()
            readFictionBook(zip.getInputStream(item).partBytes(), out)
        }
        else -> ZipFile(file).use { readEpub(it, out) }
    }
}

private fun xml(bytes: ByteArray) = Jsoup.parse(bytes.decodeMarkup(), "", Parser.xmlParser())

private fun readFictionBook(bytes: ByteArray, out: BookWriter) {
    val doc = xml(bytes)
    val media = doc.select("binary[id]").associateBy { it.id() }
    doc.select("FictionBook > body").forEach { body ->
        renderMarkup(body, out, emptyMap(), true) { ref ->
            media[ref.removePrefix("#")]?.let { Base64.getMimeDecoder().decode(it.text()) }
        }
    }
}

internal fun String.resolveBookPath(ref: String): String {
    val path = ref.substringBefore('#').substringBefore('?').decodePath()
    if (path.isEmpty()) return this
    val base = if (path.startsWith('/')) "" else substringBeforeLast('/', "")
    val parts = mutableListOf<String>()
    for (part in "$base/$path".split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> parts.removeLastOrNull()
            else -> parts.add(part)
        }
    }
    return parts.joinToString("/")
}

private fun ZipFile.bytes(path: String) = getEntry(path)?.let { getInputStream(it).partBytes() }

private fun ZipFile.document(path: String) = xml(bytes(path) ?: throw UnsupportedBookException())

private fun Element.local(tag: String) = getAllElements().filter { it.tagName().substringAfter(':') == tag }

private suspend fun readEpub(zip: ZipFile, out: BookWriter) {
    val opf = zip.bytes("META-INF/container.xml")?.let { xml(it).local("rootfile").firstOrNull()?.attr("full-path") }
        ?: zip.entries().asSequence().firstOrNull { it.name.endsWith(".opf", true) }?.name
        ?: throw UnsupportedBookException()
    val pkg = zip.document(opf)
    val items = pkg.local("item").associateBy { it.id() }
    val spine = pkg.local("spine").firstOrNull() ?: throw UnsupportedBookException()
    val nav = items.values.firstOrNull { "nav" in it.attr("properties").split(' ') }
    val ncx = items[spine.attr("toc")] ?: items.values.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
    val titles = mutableMapOf<String, MutableMap<String, String>>()
    fun add(base: String, ref: String, label: String) {
        if (ref.isBlank() || label.isBlank()) return
        val path = base.resolveBookPath(ref)
        titles.getOrPut(path) { mutableMapOf() }.putIfAbsent(ref.substringAfter('#', "").decodePath(), label)
    }
    if (nav != null) {
        val base = opf.resolveBookPath(nav.attr("href"))
        zip.bytes(base)?.let { data ->
            val sections = xml(data).local("nav")
            val toc = sections.firstOrNull { it.attr("epub:type") == "toc" } ?: sections.firstOrNull()
            toc?.local("a")?.forEach { add(base, it.attr("href"), it.text()) }
        }
    }
    if (titles.isEmpty() && ncx != null) {
        val base = opf.resolveBookPath(ncx.attr("href"))
        zip.bytes(base)?.let { data ->
            for (point in xml(data).local("navPoint")) {
                val target = point.children().firstOrNull { it.tagName().substringAfter(':') == "content" } ?: continue
                val label = point.children().firstOrNull { it.tagName().substringAfter(':') == "navLabel" } ?: continue
                add(base, target.attr("src"), label.text())
            }
        }
    }
    for (ref in spine.local("itemref")) {
        currentCoroutineContext().ensureActive()
        val item = items[ref.attr("idref")] ?: continue
        if (ref.attr("linear") == "no" || item === nav) continue
        val path = opf.resolveBookPath(item.attr("href"))
        val content = zip.bytes(path) ?: throw UnsupportedBookException()
        val labels = titles[path].orEmpty()
        labels[""]?.let(out::chapter)
        if (item.attr("media-type").startsWith("image/") && !path.endsWith(".svg", true)) {
            out.image(content)
        } else {
            val body = Jsoup.parse(content.decodeMarkup()).body()
            renderMarkup(body, out, labels - "", titles.isEmpty()) { src ->
                if (src.isBlank()) null else zip.bytes(path.resolveBookPath(src))
            }
        }
    }
}
