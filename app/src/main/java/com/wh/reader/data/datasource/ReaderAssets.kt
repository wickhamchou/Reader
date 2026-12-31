package com.wh.reader.data.datasource

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val MAX_FONT_BYTES = 64L * 1024 * 1024
private const val MAX_IMAGE_BYTES = 32L * 1024 * 1024
private val ASSET_FILE = Regex("asset-[0-9a-f-]{36}")

/** SAF is only needed during import. Each validated copy gets its own immutable file. */
internal class ReaderAssets(context: Context, root: File? = null) {
    data class FontFile(val name: String, val face: Typeface, val file: String)
    data class ImageFile(val bitmap: Bitmap, val file: String)

    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val directory by lazy { root ?: File(app.noBackupFilesDir, "reading-assets") }

    suspend fun font(uri: Uri): FontFile = withContext(Dispatchers.IO) {
        val name = fontName(uri)
        importAsset(uri, MAX_FONT_BYTES) { data, file -> FontFile(name, decodeFont(data), file) }
    }

    suspend fun image(uri: Uri): ImageFile = withContext(Dispatchers.IO) {
        importAsset(uri, MAX_IMAGE_BYTES) { data, file -> ImageFile(decodeImage(data), file) }
    }

    suspend fun font(file: String, name: String): FontFile = withContext(Dispatchers.IO) {
        FontFile(name, decodeFont(open(file, MAX_FONT_BYTES)), file)
    }

    suspend fun image(file: String): ImageFile = withContext(Dispatchers.IO) {
        ImageFile(decodeImage(open(file, MAX_IMAGE_BYTES)), file)
    }

    /** Called under the repository's asset lock after the preferences commit, never before. */
    fun prune(keep: Set<String>) {
        directory.listFiles()?.forEach { file ->
            if (file.name !in keep && ASSET_FILE.matches(file.name)) file.delete()
        }
    }

    private fun open(file: String, limit: Long): ByteBuffer {
        if (!ASSET_FILE.matches(file)) throw IOException("Invalid asset name")
        return FileChannel.open(File(directory, file).toPath(), READ).use { channel ->
            val size = channel.size()
            if (size !in 1L..limit) throw IOException("Invalid asset size")
            channel.map(FileChannel.MapMode.READ_ONLY, 0, size)
        }
    }

    private fun decodeFont(data: ByteBuffer): Typeface {
        validateFontHeader(data)
        // Font.Builder validates the face and throws instead of silently returning a system font.
        val font = Font.Builder(data).setTtcIndex(0).build()
        val family = FontFamily.Builder(font).build()
        return Typeface.CustomFallbackBuilder(family).setStyle(font.style).build()
    }

    private fun decodeImage(data: ByteBuffer): Bitmap {
        val display = app.resources.displayMetrics
        val edge = maxOf(display.widthPixels, display.heightPixels).coerceIn(1, 2560)
        // ImageDecoder applies EXIF orientation, including mirrored rotations, during decode.
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(data)) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            val pixels = width.toLong() * height
            if (width !in 1..32_768 || height !in 1..32_768 || pixels > 100_000_000L) {
                throw IOException("Invalid or oversized image dimensions")
            }
            val scale = minOf(1.0, edge.toDouble() / maxOf(width, height), sqrt(3_000_000.0 / pixels))
            decoder.setTargetSize(
                (width * scale).toInt().coerceAtLeast(1),
                (height * scale).toInt().coerceAtLeast(1),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
    }

    private fun fontName(uri: Uri): String {
        val column = OpenableColumns.DISPLAY_NAME
        val displayName = if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                val i = cursor.getColumnIndex(column)
                if (i >= 0 && cursor.moveToFirst()) cursor.getString(i) else null
            }
        } else null
        return (displayName ?: uri.lastPathSegment.orEmpty())
            .substringAfterLast('/').substringAfterLast('\\')
            .take(256).filterNot { it.isISOControl() }.trim().ifEmpty { "Font" }
    }

    /** Check the first sfnt face, including the directory bounds in a TrueType collection. */
    private fun validateFontHeader(data: ByteBuffer) {
        val size = data.remaining()
        if (size < 16) throw IOException("Truncated font")
        val face = if (data.getInt(0) == 0x74746366) { // ttcf
            val count = data.getInt(8)
            if (count !in 1..(size - 12) / 4) throw IOException("Invalid font collection")
            data.getInt(12)
        } else 0
        if (face !in 0..size - 12) throw IOException("Invalid font offset")
        when (data.getInt(face)) {
            0x00010000, 0x74727565, 0x4F54544F -> Unit // TrueType, true, OTTO
            else -> throw IOException("Unsupported font")
        }
        val tables = data.getShort(face + 4).toInt() and 0xffff
        if (tables !in 1..(size - face - 12) / 16) throw IOException("Invalid font directory")
    }

    // A provider can send an unbounded pipe. Map the private copy instead of buffering on heap.
    private suspend fun <T> importAsset(uri: Uri, maxBytes: Long, decode: (ByteBuffer, String) -> T): T {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create asset directory")
        val target = File(directory, "asset-${UUID.randomUUID()}")
        val channel = FileChannel.open(target.toPath(), CREATE_NEW, READ, WRITE)
        try {
            return channel.use { file ->
                val out = Channels.newOutputStream(file)
                val input = resolver.openInputStream(uri) ?: throw FileNotFoundException()
                input.use {
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxBytes) throw IOException("Asset too large")
                        out.write(buffer, 0, count)
                    }
                    if (total == 0L) throw IOException("Empty asset")
                    currentCoroutineContext().ensureActive()
                    val value = decode(file.map(FileChannel.MapMode.READ_ONLY, 0, total), target.name)
                    file.force(true)
                    value
                }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }
}
