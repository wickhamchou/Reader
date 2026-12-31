package com.wh.reader

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.fonts.SystemFonts
import android.media.ExifInterface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.datasource.ReaderAssets
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderAssetsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val fixtures = TemporaryFolder(context.cacheDir)
    private val assets by lazy { ReaderAssets(context, fixtures.root.resolve("assets")) }

    private fun scratchFiles() = context.cacheDir.list()!!.filter { it.startsWith("reader-") }.toSet()
    private val before = scratchFiles()

    @After
    fun noAssetsLeftInCache() {
        assertEquals(emptySet<String>(), scratchFiles() - before)
    }

    @Test
    fun largeJpegIsDownsampledAndRotatedAccordingToExif() = runBlocking {
        val photo = fixtures.newFile("背景.jpg")
        val original = Bitmap.createBitmap(3200, 1600, Bitmap.Config.RGB_565)
        try {
            photo.outputStream().use { assertTrue(original.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        } finally {
            original.recycle()
        }
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val bitmap = assets.image(Uri.fromFile(photo)).bitmap
        try {
            assertTrue(bitmap.height in 1..2560)
            assertTrue(bitmap.width.toLong() * bitmap.height <= 3_000_000L)
            assertEquals(bitmap.height.toDouble(), 2.0 * bitmap.width, 1.0)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun rejectsInvalidImageAndTruncatedFontCollection() = runBlocking {
        val photo = fixtures.newFile("corrupt.jpg").apply { writeText("not a JPEG") }
        val font = fixtures.newFile("corrupt.ttc").apply {
            writeBytes("ttcf".toByteArray() + ByteArray(12))
        }
        val imageError = runCatching { assets.image(Uri.fromFile(photo)) }.exceptionOrNull()
        val fontError = runCatching { assets.font(Uri.fromFile(font)) }.exceptionOrNull()
        assertTrue(imageError.toString(), imageError is IOException)
        assertTrue(fontError.toString(), fontError is IOException)
        assertTrue(fixtures.root.resolve("assets").listFiles()!!.isEmpty())
    }

    @Test
    fun selectedFontRemainsUsableAfterSourceIsRemoved() = runBlocking {
        val systemFont = SystemFonts.getAvailableFonts().firstNotNullOfOrNull { font ->
            font.file?.takeIf {
                font.ttcIndex == 0 && it.canRead() && it.length() in 1L..4_194_304L &&
                    it.extension.lowercase() in setOf("ttf", "otf", "ttc")
            }
        }
        assumeNotNull(systemFont)
        val source = checkNotNull(systemFont)
        val copy = source.copyTo(fixtures.root.resolve("自选字体.${source.extension}"))
        val (name, face, file) = assets.font(Uri.fromFile(copy))
        assertEquals(copy.name, name)
        assertTrue(copy.delete())
        val paint = Paint().apply { typeface = face }
        assertTrue(paint.measureText("Reader 阅读") > 0f)
        val reopened = ReaderAssets(context, fixtures.root.resolve("assets")).font(file, name)
        assertEquals(paint.measureText("Reader 阅读"), Paint().apply { typeface = reopened.face }.measureText("Reader 阅读"), 0f)
    }
}
