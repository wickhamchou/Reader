package com.wh.reader.data.repository

import android.content.Context
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class CacheRepository(context: Context) {
    private val app = context.applicationContext

    suspend fun sizeBytes(): Long = scan(delete = false)

    suspend fun clear(): Long = scan(delete = true)

    // Books (including pending imports), preferences and reading assets live outside cacheDir.
    // Walk without FOLLOW_LINKS and keep directories in place for their owners.
    private suspend fun scan(delete: Boolean): Long = withContext(Dispatchers.IO) {
        var bytes = 0L
        try {
            Files.walkFileTree(app.cacheDir.toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    ensureActive()
                    if (attrs.isRegularFile && Files.isWritable(file.parent) && Files.isWritable(file)) {
                        bytes += cacheFileBytes(file, delete)
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, error: IOException): FileVisitResult {
                    // Android may evict cache files concurrently.
                    if (error !is NoSuchFileException) throw error
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (error: SecurityException) {
            throw IOException("Cannot access the app cache", error)
        }
        bytes
    }

    private fun cacheFileBytes(file: Path, delete: Boolean): Long {
        return try {
            FileChannel.open(file, WRITE, NOFOLLOW_LINKS).use { channel ->
                val lock = channel.tryLock() ?: return 0L
                lock.use {
                    val size = channel.size()
                    if (!delete || Files.deleteIfExists(file)) size else 0L
                }
            }
        } catch (_: OverlappingFileLockException) {
            0L
        } catch (_: NoSuchFileException) {
            0L
        }
    }
}
