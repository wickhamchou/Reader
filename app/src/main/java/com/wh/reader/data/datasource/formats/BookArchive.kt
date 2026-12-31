package com.wh.reader.data.datasource.formats

import android.graphics.BitmapFactory
import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException

private const val MAX_EXPANDED_BYTES = 2_000_000_000L
private val nestedArchives = setOf(BookFormat.Zip, BookFormat.Rar, BookFormat.Cbz, BookFormat.Cbr)
private val imageSuffixes = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic", "heif")

private data class Member(val name: String, val file: File, val format: BookFormat?) {
    val title get() = name.substringAfterLast('/').substringBeforeLast('.')
}

/** Comic archives contain pages; generic archives can also contain a collection of books. */
internal suspend fun readArchive(
    source: File,
    format: BookFormat,
    out: BookWriter,
    read: suspend (File, BookFormat) -> Unit,
) {
    val members = mutableListOf<Member>()
    try {
        val comic = format == BookFormat.Cbz || format == BookFormat.Cbr
        unpack(source, out.directory, comic, members)
        val order = Collator.getInstance(Locale.CHINA) as RuleBasedCollator
        order.numericCollation = true
        members.sortWith { a, b -> order.compare(a.name, b.name) }
        val books = members.filter { it.format != null }
        if (books.isNotEmpty()) {
            for (book in books) {
                currentCoroutineContext().ensureActive()
                if (books.size > 1) out.chapter(book.title)
                read(book.file, checkNotNull(book.format))
            }
            out.fixedLayout = books.all { it.format == BookFormat.Pdf || it.format == BookFormat.Djvu }
        } else {
            for (page in members) {
                currentCoroutineContext().ensureActive()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(page.file.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue
                out.chapter(page.title)
                val target = File(out.directory, "image-${out.imageCount}")
                if (!page.file.renameTo(target)) throw UnsupportedBookException()
                out.page(BookImage(target, size = PageSize(bounds.outWidth, bounds.outHeight)))
            }
            if (out.imageCount == 0) throw UnsupportedBookException()
            out.fixedLayout = true
        }
    } finally {
        members.forEach { it.file.delete() }
    }
}

private suspend fun unpack(source: File, directory: File, comic: Boolean, members: MutableList<Member>) {
    val context = currentCoroutineContext()
    val buffer = ByteBuffer.allocateDirect(64 * 1024)
    var remaining = MAX_EXPANDED_BYTES
    var nameBudget = 4_000_000
    var headers = 0
    try {
        val archive = Archive.readNew()
        try {
            Archive.setCharset(archive, "UTF-8".toByteArray())
            Archive.readSupportFormatZip(archive)
            Archive.readSupportFormatRar(archive)
            Archive.readSupportFormatRar5(archive)
            Archive.readOpenFileName(archive, source.absolutePath.toByteArray(), buffer.capacity().toLong())
            while (true) {
                context.ensureActive()
                val entry = Archive.readNextHeader(archive)
                if (entry == 0L) break
                if (++headers > 100_000) throw UnsupportedBookException()
                if (ArchiveEntry.filetype(entry) != ArchiveEntry.AE_IFREG || ArchiveEntry.hardlink(entry) != null) continue
                // Some ZIP producers write UTF-8 names without the language encoding flag.
                val path = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.let { bytes ->
                    try {
                        bytes.decodeToString(throwOnInvalidSequence = true)
                    } catch (_: CharacterCodingException) {
                        bytes.toString(charset("GB18030"))
                    }
                } ?: continue
                if (path.length > 4096) throw UnsupportedBookException()
                val name = path.replace('\\', '/').removePrefix("./")
                if (name.startsWith('/') || name.split('/').any { it.startsWith('.') || it == "__MACOSX" }) continue
                val format = BookFormat.of(name)
                if (format in nestedArchives || (comic && format != null)) continue
                if (format == null && name.substringAfterLast('.').lowercase() !in imageSuffixes) continue
                nameBudget -= name.length
                if (nameBudget < 0 || ArchiveEntry.isEncrypted(entry)) throw UnsupportedBookException()
                if (ArchiveEntry.sizeIsSet(entry)) {
                    val size = ArchiveEntry.size(entry)
                    if (size == 0L) continue
                    if (size !in 1..remaining) throw UnsupportedBookException()
                }
                // Archive paths are labels only. Count actual output as well as advertised sizes.
                val target = File(directory, headers.toString())
                members.add(Member(name, target, format))
                target.outputStream().channel.use { channel ->
                    while (true) {
                        context.ensureActive()
                        buffer.clear()
                        Archive.readData(archive, buffer)
                        buffer.flip()
                        if (!buffer.hasRemaining()) break
                        remaining -= buffer.remaining()
                        if (remaining < 0) throw UnsupportedBookException()
                        while (buffer.hasRemaining()) channel.write(buffer)
                    }
                }
            }
        } finally {
            Archive.free(archive)
        }
    } catch (e: ArchiveException) {
        throw UnsupportedBookException(e)
    } catch (e: LinkageError) {
        throw UnsupportedBookException(e)
    }
}
