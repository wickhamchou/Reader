package com.wh.reader

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.unit.Constraints
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.formats.BookFormat
import com.wh.reader.data.datasource.formats.BookImage
import com.wh.reader.data.datasource.formats.BookPages
import com.wh.reader.data.datasource.formats.PageSize
import com.wh.reader.data.datasource.formats.importDocument
import com.wh.reader.feature.reader.rowHeight
import java.io.File
import java.util.Base64
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FixedPageTest {
    @get:Rule val files = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private suspend fun open(source: File, type: BookFormat, count: Int): BookPages {
        val imported = importDocument(source, type, null)
        assertTrue(source.delete())
        val book = IndexedText.open(files.root, imported.charCount)
        assertEquals((0 until count).map { it * 2L }, book.chapters().last().map { it.position })
        return checkNotNull(book.pages).also { assertTrue(it.fixedLayout) }
    }

    @Test
    fun pdfPreservesAspectRatioAndRendersSelectedPage() = runBlocking {
        val source = files.newFile("source")
        val doc = PdfDocument()
        try {
            listOf(Color.RED, Color.BLUE).forEachIndexed { index, color ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(120, 180, index + 1).create())
                page.canvas.drawColor(color)
                doc.finishPage(page)
            }
            source.outputStream().use(doc::writeTo)
        } finally {
            doc.close()
        }
        val pages = open(source, BookFormat.Pdf, 2)
        var size: PageSize? = null
        val second = checkNotNull(pages[2]?.render(60) { size = it })
        assertEquals(PageSize(120, 180), size)
        assertEquals(60, second.width)
        assertEquals(90, second.height)
        assertEquals(Color.BLUE, second.getPixel(30, 45))
        assertEquals(Color.RED, pages[0]?.render(120)?.getPixel(60, 90))
        val large = checkNotNull(pages[0]?.render(1800))
        assertTrue(large.width.toLong() * large.height <= 4_000_000)
        assertEquals(1.5, large.height.toDouble() / large.width, .002)
        large.recycle()
    }

    @Test
    fun djvuDecodesWaveletImageAndScalesToTargetWidth() = runBlocking {
        // A generated 32x32 black/white split test card, encoded as a single IW44 page.
        val source = files.newFile("source")
        source.writeBytes(Base64.getDecoder().decode(
            "QVQmVEZPUk0AAACXREpWTURJUk0AAAATgQABAAAALP//9788e5xJ5awxZwBGT1JNAAAAb0RKVlVJTkZP" +
                "AAAACgAgACAYAGQAFgFCRzQ0AAAAUQBigQIAIAAgAJZfHsY9YabxQA5TifaRQtonLNkgVg8GK7BIKkgq" +
                "arIBhPnQMdxbsgguTtoj2NVtvgFYCf9i1I2tlZeNWeRDOY2viGcxte6CUA==",
        ))
        var size: PageSize? = null
        val page = checkNotNull(open(source, BookFormat.Djvu, 1)[0]?.render(64) { size = it })
        assertEquals(PageSize(32, 32), size)
        assertEquals(64, page.width)
        assertEquals(64, page.height)
        assertTrue(Color.red(page.getPixel(8, 32)) < 32)
        assertTrue(Color.red(page.getPixel(56, 32)) > 220)
    }

    @Test
    fun rasterWithoutStoredDimensionsUsesOriginalBoundsAndLimitsDecodedPixels() {
        val file = files.newFile("image-0")
        val source = createBitmap(2001, 2001)
        file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        source.recycle()
        var size: PageSize? = null
        val decoded = checkNotNull(BookImage(file).render(1800) { size = it })
        assertEquals(PageSize(2001, 2001), size)
        assertTrue(decoded.width.toLong() * decoded.height <= 4_000_000)
        decoded.recycle()
    }

    @Test
    fun longComicStripsAndPanoramasStayWithinLayoutConstraints() {
        assertEquals(1620, PageSize(1200, 1800).rowHeight(1080))
        val tall = PageSize(16, 100_000).rowHeight(1080)
        val wide = PageSize(100_000, 16).rowHeight(1080)
        assertTrue(tall > 1620)
        assertTrue(wide in 1..1080)
        assertEquals(tall, Constraints.fixed(1080, tall).maxHeight)
        assertEquals(wide, Constraints.fixed(1080, wide).maxHeight)
    }
}
