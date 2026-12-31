package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Base64
import java.util.regex.Pattern

private val headerEnd = Pattern.compile("""\r?\n\r?\n""")
private val foldedHeader = Regex("""\r?\n[ \t]+""")
private val parameter = Regex(""";\s*([\w-]+)\s*=\s*(?:"([^"]*)"|([^;\s]+))""")

private fun String.parameterValue(key: String) = parameter.findAll(this)
    .firstOrNull { it.groupValues[1].equals(key, ignoreCase = true) }
    ?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }

private class MimePart(val headers: Map<String, String>, val start: Int, val end: Int) {
    val contentType = headers["content-type"].orEmpty()
    val type = contentType.substringBefore(';').trim().lowercase()
    val id = headers["content-id"].orEmpty().removeSurrounding("<", ">")
    val location = headers["content-location"].orEmpty().removeSurrounding("\"")

    fun decode(source: String): ByteArray {
        val body = source.substring(start, end)
        return when (headers["content-transfer-encoding"]?.lowercase()) {
            "base64" -> Base64.getMimeDecoder().decode(body)
            "quoted-printable" -> body.quotedPrintable()
            else -> body.toByteArray(Charsets.ISO_8859_1)
        }
    }
}

private fun String.quotedPrintable(): ByteArray {
    val out = ByteArrayOutputStream(length)
    var i = 0
    while (i < length) {
        val c = this[i++]
        if (c == '=') {
            if (startsWith("\r\n", i)) { i += 2; continue }
            if (startsWith("\n", i)) { i++; continue }
            val high = getOrNull(i)?.digitToIntOrNull(16)
            val low = getOrNull(i + 1)?.digitToIntOrNull(16)
            if (high != null && low != null) {
                out.write(high * 16 + low)
                i += 2
                continue
            }
        }
        out.write(c.code)
    }
    return out.toByteArray()
}

/** Keep byte offsets into one Latin-1 view: multipart boundaries must be found before
 * transfer decoding, and every child can use a different character set. */
internal fun readMime(bytes: ByteArray, out: BookWriter) {
    val source = String(bytes, Charsets.ISO_8859_1)
    val parts = mutableListOf<MimePart>()
    var rootId: String? = null
    var location = ""
    fun collect(start: Int, end: Int, depth: Int) {
        if (depth > 10 || parts.size >= 8192) throw UnsupportedBookException()
        val split = headerEnd.matcher(source).region(start, minOf(start + 65536, end))
        if (!split.find()) return
        val headers = source.substring(start, split.start()).replace(foldedHeader, " ")
            .lineSequence().filter { ':' in it }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val part = MimePart(headers, split.end(), end)
        if (depth == 0) {
            location = part.location.ifBlank { headers["snapshot-content-location"].orEmpty() }
        }
        if (!part.type.startsWith("multipart/")) {
            parts.add(part)
            return
        }
        val marker = part.contentType.parameterValue("boundary")?.takeIf { it.length in 1..200 }
            ?: throw UnsupportedBookException()
        if (rootId == null) rootId = part.contentType.parameterValue("start")?.removeSurrounding("<", ">")
        val boundary = Pattern.compile("""(?m)^--${Pattern.quote(marker)}(--)?[ \t]*(?:\r?\n|\z)""")
            .matcher(source).region(part.start, end)
        var child = -1
        while (boundary.find()) {
            if (child >= 0) {
                var until = boundary.start()
                if (until > child && source[until - 1] == '\n') until--
                if (until > child && source[until - 1] == '\r') until--
                collect(child, until, depth + 1)
            }
            if (boundary.group(1) != null) return
            child = boundary.end()
        }
        if (child >= 0) collect(child, end, depth + 1)
    }
    collect(0, source.length, 0)
    val html = parts.filter { it.type == "text/html" || it.type == "application/xhtml+xml" }
    val root = html.firstOrNull { it.id == rootId } ?: html.firstOrNull()
        ?: parts.firstOrNull { it.type == "text/plain" } ?: throw UnsupportedBookException()
    val text = root.decode(source).decodeMarkup(root.contentType)
    if (root.type == "text/plain") {
        out.text(text)
        return
    }

    // Resolve URI keys only against embedded resources. Never fetch an external reference.
    val base = root.headers["content-base"] ?: root.location.ifBlank { location }
    fun key(path: String): String = runCatching {
        URI(base.replace(" ", "%20")).resolve(path.replace(" ", "%20")).normalize().toString()
    }.getOrDefault(path).substringBefore('#').decodePath()
    val images = buildMap {
        for (part in parts) {
            if (!part.type.startsWith("image/") && part.type != "application/octet-stream") continue
            if (part.id.isNotBlank()) put("cid:${part.id}", part)
            if (part.location.isNotBlank()) put(key(part.location), part)
        }
    }
    renderHtml(text, out) { path ->
        val image = images[key(path)]
        if (image != null) runCatching { image.decode(source) }.getOrNull() else null
    }
}
