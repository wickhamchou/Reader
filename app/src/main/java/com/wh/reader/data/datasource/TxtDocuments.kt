package com.wh.reader.data.datasource

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class UnsupportedBookException(cause: Throwable? = null) : IOException("Unsupported book", cause)

/** SAF streams need not be seekable or have a known length. Stage a single pass locally. */
internal class TxtDocuments(private val resolver: ContentResolver) {
    fun displayName(uri: Uri): String {
        val name = if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                val column = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && it.moveToFirst()) it.getString(column) else null
            }
        } else null
        return (name ?: uri.lastPathSegment.orEmpty()).substringAfterLast('/').trim()
    }

    suspend fun copy(uri: Uri, destination: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException()
        input.use {
            destination.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                }
            }
        }
        return digest.digest().toHexString()
    }
}
