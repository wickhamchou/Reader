package com.wh.reader.data.datasource.formats

import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.readBookChapters
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfficeBookTest {
    @get:Rule val folder = TemporaryFolder()

    private fun read(format: BookFormat, vararg entries: Pair<String, String>): String {
        val source = folder.newFile("sample.${format.suffix}")
        ZipOutputStream(source.outputStream()).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data.trimIndent().toByteArray())
                zip.closeEntry()
            }
        }
        val writer = BookWriter(folder.root)
        writer.use { readOffice(source, format, it) }
        val body = writer.body.readText()
        writer.finish()
        assertEquals(listOf(Chapter("海棠", 0L)), readBookChapters(folder.root, body.length.toLong()))
        assertArrayEquals("image".toByteArray(), File(folder.root, "image-0").readBytes())
        return body
    }

    @Test
    fun docxJoinsTextRunsResolvesHeadingStylesAndKeepsTheImageInOrder() {
        val body = read(
            BookFormat.Docx,
            "word/styles.xml" to """
                <w:styles xmlns:w="urn:word">
                  <w:style w:styleId="42"><w:name w:val="标题 1"/></w:style>
                </w:styles>
            """,
            "word/_rels/document.xml.rels" to """
                <Relationships><Relationship Id="rPic" Type="urn:rels/image" Target="media/a%20b.png"/></Relationships>
            """,
            "word/document.xml" to """
                <w:document xmlns:w="urn:word" xmlns:a="urn:drawing" xmlns:r="urn:rels"><w:body>
                  <w:p><w:pPr><w:pStyle w:val="42"/></w:pPr><w:r><w:t>海</w:t></w:r><w:r><w:t>棠</w:t></w:r></w:p>
                  <w:p><w:r><w:t>桥头</w:t><w:br/><w:t>有人</w:t></w:r>
                    <w:del><w:r><w:t>删除</w:t></w:r></w:del>
                    <w:drawing><a:blip r:embed="rPic"/></w:drawing><w:r><w:t>归来</w:t></w:r>
                  </w:p>
                </w:body></w:document>
            """,
            "word/media/a b.png" to "image",
        )
        assertEquals("海棠\n桥头\n有人\n\uFFFC\n归来\n", body)
    }

    @Test
    fun odtReadsMixedParagraphContentAndPackagedPictures() {
        val body = read(
            BookFormat.Odt,
            "content.xml" to """
                <office:document-content xmlns:office="urn:office" xmlns:text="urn:text"
                    xmlns:draw="urn:draw" xmlns:xlink="urn:link"><office:body><office:text>
                  <text:h text:outline-level="1">海棠</text:h>
                  <text:p>天<text:span>青</text:span><text:s text:c="2"/>色</text:p>
                  <text:p><draw:frame><draw:image xlink:href="./Pictures/a.png"/></draw:frame></text:p>
                  <text:p>雨<text:line-break/>后</text:p>
                </office:text></office:body></office:document-content>
            """,
            "Pictures/a.png" to "image",
        )
        assertEquals("海棠\n天青  色\n\uFFFC\n雨\n后\n", body)
    }
}
