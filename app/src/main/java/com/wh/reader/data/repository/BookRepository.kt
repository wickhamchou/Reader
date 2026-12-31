package com.wh.reader.data.repository

import android.content.ContentResolver
import android.net.Uri
import androidx.room.withTransaction
import com.wh.reader.data.database.BookEntity
import com.wh.reader.data.database.ReaderDatabase
import com.wh.reader.data.database.ReadingHistory
import com.wh.reader.data.database.ReadingProgress
import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.TxtDocuments
import com.wh.reader.data.datasource.TxtNormalizer
import com.wh.reader.data.datasource.UnsupportedBookException
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DuplicateBookException : IOException("Book already imported")
class WrongSourceException : IOException("Source content does not match this book")

data class OpenBook(val title: String, val document: IndexedText, val progress: ReadingProgress?)

internal class ReadingVisit(val start: ReadingProgress) {
    // Assigned only after the first successful transaction, under progressWrites.
    var id: Long? = null
}

class BookRepository(
    private val db: ReaderDatabase,
    resolver: ContentResolver,
    private val root: File,
    private val onReconcile: suspend (Set<Long>) -> Unit = {},
    private val onBooksRemoved: suspend (Set<Long>) -> Unit = {},
) {
    private val dao = db.books()
    private val documents = TxtDocuments(resolver)
    private val writes = Mutex()
    private val progressWrites = Mutex()
    val books = dao.observe()
    val bookCount = dao.observeCount()
    val history = dao.observeHistory()

    suspend fun openBook(id: Long): OpenBook {
        val entry = dao.book(id) ?: throw IOException("Book removed")
        val document = IndexedText.open(File(root, entry.directory), entry.charCount)
        // An immediate reopen must see the previous session's final checkpoint.
        val progress = progressWrites.withLock { dao.progress(id) }
        return OpenBook(entry.title, document, progress)
    }

    internal suspend fun saveProgress(progress: ReadingProgress, visit: ReadingVisit) {
        val start = visit.start
        require(start.bookId == progress.bookId)
        val duration = (progress.totalReadingTime - start.totalReadingTime).coerceAtLeast(0L)
        progressWrites.withLock {
            val id = visit.id
            visit.id = db.withTransaction {
                dao.saveProgress(progress)
                if (id == null) {
                    dao.insertVisit(
                        ReadingHistory(
                            bookId = progress.bookId,
                            openedAt = start.lastReadTime,
                            openedProgress = start.progress,
                            lastReadTime = progress.lastReadTime,
                            progress = progress.progress,
                            duration = duration,
                        ),
                    )
                } else {
                    dao.updateVisit(id, progress.bookId, progress.lastReadTime, progress.progress, duration)
                    id
                }
            }
        }
    }

    internal suspend fun finishVisit(visit: ReadingVisit) {
        progressWrites.withLock { visit.id?.let { dao.closeVisit(it) } }
    }

    suspend fun removeHistory(visitId: Long) {
        progressWrites.withLock { dao.removeHistory(visitId) }
    }

    suspend fun clearHistory() {
        progressWrites.withLock { dao.clearHistory() }
    }

    suspend fun importBook(
        uri: Uri,
        forcedEncoding: String? = null,
        expectedFingerprint: String? = null,
        shelfId: Long? = null,
        onName: (String) -> Unit = {},
    ): Long = withContext(Dispatchers.IO) {
        writes.withLock {
            val name = documents.displayName(uri)
            if (name.isNotBlank()) onName(name)
            if (!name.endsWith(".txt", ignoreCase = true)) throw UnsupportedBookException()
            val token = UUID.randomUUID().toString()
            val staging = File(root, "pending-$token")
            if (!staging.mkdirs()) throw IOException("Cannot create temporary directory")
            try {
                val source = File(staging, "source")
                val fingerprint = documents.copy(uri, source)
                val existing = dao.find(fingerprint)
                if (expectedFingerprint != null && existing?.fingerprint != expectedFingerprint) {
                    throw WrongSourceException()
                }
                if (existing != null && isAvailable(existing)) throw DuplicateBookException()
                val text = TxtNormalizer.normalize(
                    source, File(staging, "content.txt"), File(staging, "index.bin"),
                    existing?.encoding ?: forcedEncoding,
                )
                val book = BookEntity(
                    title = name.dropLast(4).trim().ifEmpty { name },
                    directory = "book-$token",
                    fingerprint = fingerprint,
                    fileSize = source.length(),
                    sourceUri = uri.toString(),
                    sourceName = name,
                    encoding = text.encoding,
                    charCount = text.charCount,
                    importTime = System.currentTimeMillis(),
                    preview = text.preview,
                )
                if (!source.delete()) throw IOException("Cannot release temporary copy")
                currentCoroutineContext().ensureActive()
                // The directory rename and DB write are one non-cancellable publication step.
                withContext(NonCancellable) {
                    val destination = File(root, book.directory)
                    if (!staging.renameTo(destination)) throw IOException("Cannot publish book")
                    try {
                        if (existing == null) {
                            db.withTransaction {
                                val id = dao.insert(book)
                                if (shelfId != null) db.shelves().addBooks(shelfId, setOf(id))
                                id
                            }
                        } else {
                            dao.relink(existing.id, book.directory, book.sourceUri, book.sourceName)
                            deleteDirectory(existing.directory)
                            existing.id
                        }
                    } catch (e: Exception) {
                        destination.deleteRecursively()
                        throw e
                    }
                }
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
        }
    }

    suspend fun rename(id: Long, title: String) {
        val trimmed = title.trim()
        require(trimmed.isNotEmpty())
        check(dao.rename(id, trimmed) == 1)
    }

    suspend fun remove(ids: Set<Long>) = withContext(Dispatchers.IO) {
        writes.withLock {
            // Commit metadata first. A process interruption can only leave unreferenced files.
            withContext(NonCancellable) {
                dao.remove(ids).forEach(::deleteDirectory)
                onBooksRemoved(ids)
            }
        }
    }

    // Only details and duplicate imports need the full index check. Opening the
    // reader still checks just the endpoints and the blocks it actually reads.
    suspend fun isAvailable(book: BookEntity): Boolean = try {
        IndexedText.open(File(root, book.directory), book.charCount).validateIndex()
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    suspend fun reconcile() = withContext(Dispatchers.IO) {
        writes.withLock {
            val books = dao.storedBooks()
            val keep = books.mapTo(mutableSetOf()) { it.directory }
            root.list()?.filterNot(keep::contains)?.forEach(::deleteDirectory)
            onReconcile(books.mapTo(mutableSetOf()) { it.id })
        }
    }

    private fun deleteDirectory(name: String) {
        if (name.matches(Regex("(book|pending)-[0-9a-f-]{36}"))) {
            File(root, name).deleteRecursively()
        }
    }
}
