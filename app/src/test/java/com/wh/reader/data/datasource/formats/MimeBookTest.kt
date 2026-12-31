package com.wh.reader.data.datasource.formats

import java.io.File
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MimeBookTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun choosesTheRelatedRootAndResolvesCidAndRelativeImages() {
        val source = """
            MIME-Version: 1.0
            Content-Type: multipart/related; start="<page>";
             boundary="--=_part+1"

            Preamble
            ----=_part+1
            Content-Type: text/html

            <p>This is a frame, not the root.</p>
            ----=_part+1
            Content-Type: text/html; charset=UTF-8
            Content-Location: https://example.org/books/index.html
            Content-Transfer-Encoding: quoted-printable
            Content-ID: <page>

            <h1>=E6=97=A5=
            =E5=87=BA</h1>
            <img src=3D"cid:first"><img src=3D"../second.png">
            ----=_part+1
            Content-Type: image/png
            Content-Transfer-Encoding: base64
            Content-ID: <first>

            AQID
            ----=_part+1
            Content-Type: image/png
            Content-Location: https://example.org/second.png
            Content-Transfer-Encoding: quoted-printable

            =00=FF
            ----=_part+1--
            Epilogue
        """.trimIndent().replace("\n", "\r\n")
        val writer = BookWriter(folder.root)
        writer.use { readMime(source.toByteArray(), it) }
        assertEquals("日出\n\uFFFC\n\uFFFC\n", writer.body.readText())
        assertArrayEquals(byteArrayOf(1, 2, 3), File(folder.root, "image-0").readBytes())
        assertArrayEquals(byteArrayOf(0, -1), File(folder.root, "image-1").readBytes())
    }

    @Test
    fun decodesChineseBase64WithinNestedMultipartAlternative() {
        val html = "<p>又见海棠。</p>".toByteArray(charset("GB18030"))
        val source = """
            Content-Type: multipart/related; boundary=outer

            --outer
            Content-Type: multipart/alternative; boundary=inner

            --inner
            Content-Type: text/plain

            Fallback
            --inner
            Content-Type: text/html; charset="GB18030"
            Content-Transfer-Encoding: BASE64

            ${Base64.getEncoder().encodeToString(html)}
            --inner--
            --outer--
        """.trimIndent()
        val writer = BookWriter(folder.root)
        writer.use { readMime(source.toByteArray(), it) }
        assertEquals("又见海棠。\n", writer.body.readText())
    }
}
