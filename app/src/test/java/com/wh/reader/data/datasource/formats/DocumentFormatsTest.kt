package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.IndexedText
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The same short book should yield identical navigation regardless of the source format.
 * “第一章” is ordinary text; only the two unnumbered titles are real headings. */
class DocumentFormatsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun checkBook(file: File) = runBlocking {
        val format = checkNotNull(BookFormat.of(file.name))
        val normalized = importDocument(file, format, null)
        val book = IndexedText.open(folder.root, normalized.charCount)
        val expected = "Dawn\n第一章\nDusk\nEnd\n"
        assertEquals(expected, book.read(0).text)
        val chapters = book.chapters().last()
        assertEquals(listOf(Chapter("Dawn", 0), Chapter("Dusk", expected.indexOf("Dusk").toLong())), chapters)
        assertEquals(chapters.last().position, book.search("Dusk").last().hits.single().position)
    }

    @Test
    fun umdChapterBoundaryCanSplitAParagraphAfterCrLfNormalization() {
        val file = folder.newFile("book.umd")
        val first = "Dawn\r\n第一章"
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { it.write((first + "Dusk\u2028End").toByteArray(Charsets.UTF_16LE)) }
        DataOutputStream(file.outputStream()).use { out ->
            fun attachment(id: Int, data: ByteArray) {
                out.write('$'.code)
                out.writeInt(Integer.reverseBytes(id))
                out.writeInt(Integer.reverseBytes(data.size + 9))
                out.write(data)
            }
            out.writeInt(0x899B9ADE.toInt())
            out.write(byteArrayOf(35, 1, 0, 0, 8, 1, 0, 0))
            out.write(byteArrayOf(35, 0x83.toByte(), 0, 0, 9, 1, 0, 0, 0))
            attachment(1, byteArrayOf(0, 0, 0, 0, (first.length * 2).toByte(), 0, 0, 0))
            out.write(byteArrayOf(35, 0x84.toByte(), 0, 0, 9, 2, 0, 0, 0))
            fun title(value: String) = byteArrayOf((value.length * 2).toByte()) + value.toByteArray(Charsets.UTF_16LE)
            attachment(2, title("Dawn") + title("Dusk"))
            attachment(3, compressed.toByteArray())
        }
        checkBook(file)
    }

    private fun office(name: String, entry: String, xml: String): File = folder.newFile(name).apply {
        ZipOutputStream(outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(entry))
            zip.write(xml.trimIndent().toByteArray())
            zip.closeEntry()
        }
    }

    @Test
    fun docxUsesDirectOutlineLevelsAndExcludesMovedText() {
        checkBook(office("book.docx", "word/document.xml", """
            <w:document xmlns:w="urn:word"><w:body>
              <w:p><w:pPr><w:outlineLvl w:val="0"/></w:pPr><w:r><w:t>Dawn</w:t></w:r></w:p>
              <w:p><w:moveFrom><w:r><w:t>Dusk</w:t></w:r></w:moveFrom><w:r><w:t>第一章</w:t></w:r></w:p>
              <w:p><w:pPr><w:outlineLvl w:val="1"/></w:pPr><w:r><w:t>Dusk</w:t></w:r></w:p>
              <w:p><w:pPr><w:outlineLvl w:val="9"/></w:pPr><w:r><w:t>End</w:t></w:r></w:p>
            </w:body></w:document>
        """))
    }

    @Test
    fun odtSkipsThePrintedContentsAndEditorialComments() {
        checkBook(office("book.odt", "content.xml", """
            <office:document-content xmlns:office="urn:office" xmlns:text="urn:text"><office:body><office:text>
              <text:table-of-content><text:p>Dusk</text:p></text:table-of-content>
              <text:h>Dawn</text:h>
              <text:p>第一<office:annotation><text:p>Dusk</text:p></office:annotation>章</text:p>
              <text:h>Du<text:span>sk</text:span></text:h>
              <text:p>End</text:p>
            </office:text></office:body></office:document-content>
        """))
    }

    @Test
    fun rtfKeepsBothOutlineLevelsAndTheUnterminatedFinalParagraph() {
        val file = folder.newFile("book.rtf")
        file.writeText(
            """{\rtf1\ansi\uc1\pard\outlinelevel0 Dawn\par\pard \u31532?\u19968?\u31456?\par""" +
                """\pard\outlinelevel1 Dusk\par\pard End}""",
        )
        checkBook(file)
    }

    @Test
    fun mhtmlUsesTheSelectedXhtmlPartAndItsNestedHeadings() {
        val file = folder.newFile("book.mhtml")
        val html = "<h1>Dawn</h1><p>第一章</p><h2>Du<em>sk</em></h2><p>End</p>"
        file.writeText("""
            Content-Type: multipart/related; boundary=doc; start="<book>"

            --doc
            Content-Type: text/html

            <h1>Other frame</h1>
            --doc
            Content-ID: <book>
            Content-Type: application/xhtml+xml; charset=UTF-8
            Content-Transfer-Encoding: base64

            ${Base64.getEncoder().encodeToString(html.toByteArray())}
            --doc--
        """.trimIndent().replace("\n", "\r\n"))
        checkBook(file)
    }
}
