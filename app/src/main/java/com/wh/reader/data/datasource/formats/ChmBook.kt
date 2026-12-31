package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import org.jchmlib.ChmFile
import org.jchmlib.ChmTopicsTree
import org.jsoup.Jsoup

internal fun readChm(source: File, out: BookWriter) {
    val magic = source.inputStream().use { it.readNBytes(4) }
    if (String(magic, Charsets.US_ASCII) != "ITSF") throw UnsupportedBookException()
    try {
        val book = ChmFile(source.absolutePath)
        // jchmlib 0.5.4 opens a RandomAccessFile without exposing close(). Release the handle
        // before the import deletes its temporary file, including on a failed member read.
        val field = ChmFile::class.java.declaredFields.first { it.type == RandomAccessFile::class.java }
        field.isAccessible = true
        (field.get(book) as RandomAccessFile).use { book.render(out) }
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw UnsupportedBookException(e)
    }
}

private fun ChmFile.bytes(path: String): ByteArray? {
    val member = resolveObject(path) ?: return null
    if (member.length !in 0..MAX_PART.toLong()) throw UnsupportedBookException()
    val input = retrieveObject(member) ?: return null
    return ByteArray(input.remaining()).also { input.get(it) }
}

private fun ChmFile.render(out: BookWriter) {
    val entries = linkedMapOf<String, MutableMap<String, String>>()
    fun add(ref: String, title: String = "") {
        val target = ref.replace('\\', '/')
        val path = "/" + "".resolveBookPath(target)
        if (!path.isChmPage() || resolveObject(path) == null) return
        val labels = entries.getOrPut(path.lowercase()) { mutableMapOf() }
        if (title.isNotBlank()) labels.putIfAbsent(target.substringAfter('#', "").decodePath(), title)
    }

    // Keep the compiled help order, then append unlisted pages (or all pages if no TOC).
    if ((resolveObject("/@contents")?.length ?: 0L) > MAX_PART) throw UnsupportedBookException()
    val stack = ArrayDeque<ChmTopicsTree>()
    topicsTree?.let(stack::addLast)
    while (stack.isNotEmpty()) {
        val topic = stack.removeLast()
        add(topic.path.orEmpty(), topic.title.orEmpty())
        for (child in topic.children.asReversed()) stack.addLast(child)
    }
    if (entries.isEmpty()) add(homeFile.orEmpty())
    enumerate(ChmFile.CHM_ENUMERATE_USER) { if (it.path.isChmPage()) add(it.path) }
    if (entries.isEmpty()) throw UnsupportedBookException()
    for ((path, labels) in entries) {
        val data = bytes(path) ?: throw UnsupportedBookException()
        val start = String(data, 0, minOf(data.size, 2048), Charsets.ISO_8859_1)
        // A single CHM can contain several encodings. The page declaration wins.
        val fallback = if (start.contains("charset", ignoreCase = true) ||
            start.contains("encoding", ignoreCase = true) || start.startsWith("ï»¿")
        ) "" else "charset=$encoding"
        val page = Jsoup.parse(data.decodeMarkup(fallback))
        if (labels.isEmpty()) {
            val title = page.title().ifBlank { page.selectFirst("h1, h2")?.text().orEmpty() }
            out.chapter(title.ifBlank { path.substringAfterLast('/').substringBeforeLast('.') })
        } else {
            labels[""]?.let(out::chapter)
        }
        renderMarkup(page.body(), out, labels - "", detectHeadings = false) { ref ->
            if (ref.isBlank() || ':' in ref) null else bytes("/" + path.resolveBookPath(ref.replace('\\', '/')))
        }
    }
}

private fun String.isChmPage() = substringAfterLast('.').lowercase() in setOf("htm", "html", "xhtml", "shtml")
