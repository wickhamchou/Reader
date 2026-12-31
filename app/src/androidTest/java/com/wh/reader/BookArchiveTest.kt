package com.wh.reader

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.formats.BookFormat
import com.wh.reader.data.datasource.formats.PageSize
import com.wh.reader.data.datasource.formats.importDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookArchiveTest {
    @get:Rule val files = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private fun zip(vararg entries: Pair<String, ByteArray>): File = files.newFile("source").also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private suspend fun open(file: File, format: BookFormat): IndexedText {
        val result = importDocument(file, format, null)
        assertFalse(files.root.list().orEmpty().any { it.toIntOrNull() != null })
        return IndexedText.open(files.root, result.charCount)
    }

    @Test
    fun zipCombinesBooksInNumericOrderAndSkipsNestedArchives() = runBlocking {
        val file = zip(
            "书/第10卷.txt" to "河畔".toByteArray(),
            "书/第2卷.txt" to "渡口".toByteArray(),
            "书/第3卷.zip" to "nested".toByteArray(),
            "__MACOSX/._copy.txt" to "metadata".toByteArray(),
        )
        val book = open(file, BookFormat.Zip)
        assertEquals("渡口\n河畔\n", book.read(0).text)
        assertEquals(listOf(Chapter("第2卷", 0), Chapter("第10卷", 3)), book.chapters().last())
    }

    @Test
    fun cbzRendersActualImagesInPageOrderAndIgnoresText() = runBlocking {
        fun page(color: Int) = ByteArrayOutputStream().use { output ->
            val bitmap = Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
        val file = zip(
            "10.png" to page(Color.BLUE), "2.PNG" to page(Color.RED),
            "readme.txt" to "notes".toByteArray(),
        )
        val book = open(file, BookFormat.Cbz)
        val pages = checkNotNull(book.pages)
        assertTrue(pages.fixedLayout)
        assertEquals(PageSize(4, 6), pages[0]?.size)
        assertEquals(Color.RED, pages[0]?.render(16)?.getPixel(0, 0))
        assertEquals(Color.BLUE, pages[2]?.render(16)?.getPixel(0, 0))
    }

    @Test
    fun rarDecodesAnUncompressedEntry() = runBlocking {
        // RAR4, one stored file named book.txt containing "Reader archive\n".
        val file = files.newFile("source")
        file.writeBytes(Base64.getDecoder().decode(
            "UmFyIRoHAM+QcwAADQAAAAAAAACU7nQAgCgADwAAAA8AAAADGPTU/gAAIVAUMAgApIEAAGJvb2sudHh0UmVhZGVyIGFyY2hpdmUKxD17AEAHAA==",
        ))
        assertEquals("Reader archive\n", open(file, BookFormat.Rar).read(0).text)
    }
}
