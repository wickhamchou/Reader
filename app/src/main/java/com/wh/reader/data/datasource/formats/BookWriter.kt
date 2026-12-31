package com.wh.reader.data.datasource.formats

import com.wh.reader.data.database.BookEntity
import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.NormalizedText
import com.wh.reader.data.datasource.TxtNormalizer
import com.wh.reader.data.datasource.UnsupportedBookException
import com.wh.reader.data.datasource.isBinaryControl
import com.wh.reader.data.datasource.writeBookChapters
import java.io.Closeable
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class BookFormat(val suffix: String) {
    Txt("txt"), Markdown("md"), Html("html"), Htm("htm"), Mht("mht"), Mhtml("mhtml"),
    Epub("epub"), Epub3("epub3"), Fb2("fb2"), Fb2Zip("fb2.zip"), Umd("umd"),
    Mobi("mobi"), Azw("azw"), Azw3("azw3"), Prc("prc"), Chm("chm"),
    Docx("docx"), Odt("odt"), Rtf("rtf"), Pdf("pdf"), Djvu("djvu"),
    Cbz("cbz"), Cbr("cbr"), Zip("zip"), Rar("rar");

    companion object {
        fun of(name: String) = entries.firstOrNull { name.endsWith(".${it.suffix}", ignoreCase = true) }
    }
}

// Original TXT entries store just the charset. For other formats record enough
// information to reproduce a manual import even if the repair file was renamed.
internal val BookEntity.formatLabel get() = encoding.substringBefore(':')
internal val BookEntity.sourceFormat get() = BookFormat.of(".$formatLabel") ?: BookFormat.Txt
internal val BookEntity.sourceCharset: String?
    get() = if (sourceFormat == BookFormat.Txt) encoding
    else encoding.substringAfter(':', "").substringBefore(':').ifEmpty { null }
internal val BookEntity.pageCount: Long? get() = if (encoding.endsWith(":pages")) charCount / 2 else null

internal suspend fun importDocument(source: File, format: BookFormat, encoding: String?): NormalizedText {
    val directory = checkNotNull(source.parentFile)
    val content = File(directory, "content.txt")
    val index = File(directory, "index.bin")
    if (format == BookFormat.Txt) return TxtNormalizer.normalize(source, content, index, encoding)
    val writer = BookWriter(directory)
    writer.use { it.read(source, format, encoding) }
    val text = TxtNormalizer.normalize(writer.body, content, index, "UTF-8")
    writer.finish()
    return text.copy(
        encoding = buildString {
            append(format.suffix.uppercase())
            if (encoding != null || writer.fixedLayout) append(':').append(encoding.orEmpty())
            if (writer.fixedLayout) append(":pages")
        },
        preview = if (writer.fixedLayout) "${writer.imageCount} 页" else text.preview.replace("\uFFFC", "").trim(),
    )
}

private suspend fun BookWriter.read(source: File, format: BookFormat, encoding: String?) {
    currentCoroutineContext().ensureActive()
    when (format) {
        BookFormat.Txt -> source.bufferedReader(charset(detectEncoding(source, encoding))).useLines { lines ->
            lines.forEach { text(it) }
        }
        BookFormat.Markdown, BookFormat.Html, BookFormat.Htm, BookFormat.Mht, BookFormat.Mhtml ->
            readWeb(source, format, this, encoding)
        BookFormat.Docx, BookFormat.Odt -> readOffice(source, format, this)
        BookFormat.Epub, BookFormat.Epub3, BookFormat.Fb2, BookFormat.Fb2Zip ->
            readStructured(source, format, this)
        BookFormat.Mobi, BookFormat.Azw, BookFormat.Azw3, BookFormat.Prc -> readKindle(source, this)
        BookFormat.Chm -> readChm(source, this)
        BookFormat.Umd -> readUmd(source, this)
        BookFormat.Rtf -> readRtf(source, this)
        BookFormat.Pdf, BookFormat.Djvu -> readPages(source, format, this)
        BookFormat.Cbz, BookFormat.Cbr, BookFormat.Zip, BookFormat.Rar ->
            readArchive(source, format, this) { file, type -> read(file, type, encoding) }
    }
}

/** All parsers emit LF-terminated paragraphs. Offsets match the original UTF-16 text index,
 * even for image-only pages, which occupy one object character plus a line break. */
internal class BookWriter(val directory: File) : Closeable {
    val body = File(directory, "body.tmp")
    private val output = body.bufferedWriter()
    private val chapters = mutableListOf<Chapter>()
    private val images = linkedMapOf<Long, BookImage>()
    private var position = 0L
    private var totalBytes = 0L
    val imageCount get() = images.size
    var fixedLayout = false

    fun chapter(title: String) {
        val label = title.trim().take(256)
        if (label.isNotEmpty() && chapters.lastOrNull()?.position != position && chapters.size < 100_000) {
            chapters.add(Chapter(label, position))
        }
    }

    fun text(value: String) {
        val cleaned = value.replace("\r\n", "\n").replace('\r', '\n')
            .filterNot { it.isBinaryControl() || it == '\uFEFF' }
        output.write(cleaned)
        output.write("\n")
        position += cleaned.length + 1
        if (position > 128L * 1024 * 1024) throw UnsupportedBookException()
    }

    fun image(bytes: ByteArray) = image(bytes.inputStream())

    fun image(input: InputStream) {
        val target = File(directory, "image-$imageCount")
        target.outputStream().use { stream ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                totalBytes += n
                if (totalBytes > 2_000_000_000L) throw UnsupportedBookException()
                stream.write(buffer, 0, n)
            }
        }
        page(BookImage(target))
    }

    fun page(image: BookImage) {
        if (imageCount >= 100_000) throw UnsupportedBookException()
        images[position] = image
        text("\uFFFC")
    }

    override fun close() = output.close()

    fun finish() {
        check(body.delete())
        if (images.isNotEmpty()) BookPages.write(directory, images, fixedLayout)
        val valid = chapters.filter { it.position < position }
        if (valid.isNotEmpty()) writeBookChapters(directory, valid)
    }
}
