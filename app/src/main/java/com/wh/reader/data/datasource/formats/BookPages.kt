package com.wh.reader.data.datasource.formats

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import com.github.axet.djvulibre.DjvuLibre
import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Wide spreads can use the extra horizontal detail without increasing the pixel budget.
internal const val MAX_RENDER_WIDTH = 2_560
private const val MAX_HEIGHT = 4096
private const val MAX_PIXELS = 4_000_000
private const val SIZED_IMAGE = -1

internal class BookPages private constructor(
    val fixedLayout: Boolean,
    private val images: Map<Long, BookImage>,
) {
    operator fun get(offset: Long) = images[offset]

    fun validate() {
        if (images.values.any { !it.file.isFile || it.file.length() == 0L }) throw IOException("Missing page")
    }

    companion object {
        fun write(dir: File, images: Map<Long, BookImage>, fixed: Boolean) {
            DataOutputStream(File(dir, "images.bin").outputStream().buffered()).use { out ->
                out.writeBoolean(fixed)
                out.writeInt(images.size)
                images.forEach { (offset, page) ->
                    out.writeLong(offset)
                    out.writeUTF(page.file.name)
                    val size = page.size
                    if (size == null) {
                        out.writeInt(page.index)
                    } else {
                        // Comic pages use individual files. A marker replaces their otherwise zero index.
                        out.writeInt(SIZED_IMAGE)
                        out.writeInt(size.width)
                        out.writeInt(size.height)
                    }
                }
            }
        }

        fun open(dir: File, length: Long): BookPages? {
            val manifest = File(dir, "images.bin")
            if (!manifest.exists()) return null
            return DataInputStream(manifest.inputStream().buffered()).use { input ->
                val fixed = input.readBoolean()
                val count = input.readInt()
                if (count !in 1..100_000) throw IOException("Invalid image count")
                if (fixed && length != count * 2L) throw IOException("Incomplete page manifest")
                val images = mutableMapOf<Long, BookImage>()
                val safeName = Regex("(image-[0-9]+|pages-[0-9]+\\.(pdf|djvu))")
                repeat(count) {
                    val offset = input.readLong()
                    if (fixed && offset != it * 2L) throw IOException("Missing fixed page")
                    val name = input.readUTF()
                    val record = input.readInt()
                    val size = if (record == SIZED_IMAGE) {
                        val w = input.readInt()
                        val h = input.readInt()
                        if (w <= 0 || h <= 0 || !name.startsWith("image-")) throw IOException("Invalid image size")
                        PageSize(w, h)
                    } else null
                    val index = if (size == null) record else 0
                    if (!safeName.matches(name) || offset !in 0 until length || index !in 0..99_999) {
                        throw IOException("Invalid image index")
                    }
                    images[offset] = BookImage(File(dir, name), index, size)
                }
                BookPages(fixed, images)
            }
        }
    }
}

private fun <T> File.pdf(read: (PdfRenderer) -> T): T {
    val fd = ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_ONLY)
    return fd.use { PdfRenderer(it).use(read) }
}

private fun <T> File.djvu(read: (DjvuLibre) -> T): T = inputStream().use {
    val book = DjvuLibre(it.fd)
    try {
        read(book)
    } finally {
        book.close()
    }
}

internal fun readPages(source: File, format: BookFormat, out: BookWriter) {
    val file = File(out.directory, "pages-${out.imageCount}.${format.suffix}")
    source.copyTo(file)
    val count = try {
        if (format == BookFormat.Pdf) file.pdf { it.pageCount } else {
            val header = file.inputStream().use { it.readNBytes(8) }
            if (String(header, Charsets.US_ASCII) != "AT&TFORM") throw UnsupportedBookException()
            file.djvu { it.pagesCount }
        }
    } catch (e: Exception) {
        throw UnsupportedBookException(e)
    } catch (e: LinkageError) {
        throw UnsupportedBookException(e)
    }
    if (count !in 1..100_000) throw UnsupportedBookException()
    out.fixedLayout = true
    repeat(count) {
        out.chapter("第 ${it + 1} 页")
        out.page(BookImage(file, it))
    }
}

internal data class PageSize(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0)
    }

    fun canvas(target: Int): Bitmap {
        val scale = minOf(
            target.coerceIn(1, MAX_RENDER_WIDTH).toDouble() / width,
            MAX_HEIGHT.toDouble() / height,
            sqrt(MAX_PIXELS / (width.toDouble() * height)),
        )
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceIn(1, MAX_PIXELS / w)
        return createBitmap(w, h).apply { eraseColor(Color.WHITE) }
    }

    fun sampleSize(target: Int): Int {
        val maxWidth = (target.coerceIn(1, MAX_RENDER_WIDTH) * 2).coerceAtMost(4_096)
        var sample = 1
        while (true) {
            // Some decoders round odd dimensions up. Budget for the larger result.
            val w = 1 + (width - 1) / sample
            val h = 1 + (height - 1) / sample
            if (w <= maxWidth && h <= MAX_HEIGHT && w.toLong() * h <= MAX_PIXELS) return sample
            sample *= 2
        }
    }
}

internal data class BookImage(val file: File, val index: Int = 0, val size: PageSize? = null) {
    fun render(width: Int, onSize: (PageSize) -> Unit = {}): Bitmap? = when (file.extension) {
        "pdf" -> file.pdf { book ->
            book.openPage(index).use { page ->
                PageSize(page.width, page.height).also(onSize).canvas(width).also {
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
        "djvu" -> file.djvu { book ->
            val info = book.getPageInfo(index)
            PageSize(info.width, info.height).also(onSize).canvas(width).also {
                book.renderPage(it, index, 0, 0, it.width, it.height, 0, 0, it.width, it.height)
            }
        }
        else -> {
            val opts = BitmapFactory.Options()
            val bounds = size ?: run {
                opts.inJustDecodeBounds = true
                BitmapFactory.decodeFile(file.path, opts)
                opts.inJustDecodeBounds = false
                PageSize(opts.outWidth, opts.outHeight)
            }
            onSize(bounds)
            opts.inSampleSize = bounds.sampleSize(width)
            BitmapFactory.decodeFile(file.path, opts)
        }
    }
}
