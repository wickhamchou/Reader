package com.wh.reader.data.repository

import android.content.ContentResolver
import android.net.Uri
import androidx.room.withTransaction
import com.wh.reader.data.database.BookEntity
import com.wh.reader.data.database.ReaderDatabase
import com.wh.reader.data.database.ReadingHistory
import com.wh.reader.data.database.ReadingProgress
import com.wh.reader.data.datasource.CHAPTER_RULE_FILE
import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.NAME_RULE_FILE
import com.wh.reader.data.datasource.NameRule
import com.wh.reader.data.datasource.TxtDocuments
import com.wh.reader.data.datasource.UnsupportedBookException
import com.wh.reader.data.datasource.formats.BookFormat
import com.wh.reader.data.datasource.formats.importDocument
import com.wh.reader.data.datasource.formats.pageCount
import com.wh.reader.data.datasource.formats.sourceCharset
import com.wh.reader.data.datasource.formats.sourceFormat
import com.wh.reader.data.datasource.loadNameRules
import com.wh.reader.data.datasource.loadNames
import com.wh.reader.data.datasource.saveNameRules
import com.wh.reader.data.datasource.saveNames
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
    private val nameWrites = Mutex()
    val books = dao.observe()
    val bookCount = dao.observeCount()
    val history = dao.observeHistory()

    suspend fun openBook(id: Long): OpenBook {
        val entry = dao.book(id) ?: throw IOException("Book removed")
        val document = openDocument(entry)
        // An immediate reopen must see the previous session's final checkpoint.
        val progress = progressWrites.withLock { dao.progress(id) }
        return OpenBook(entry.title, document, progress)
    }

    // A new reader can open while the previous reader's writes are still pending.
    internal suspend fun loadNames(document: IndexedText) = nameWrites.withLock {
        document.loadNames() to root.loadNameRules()
    }

    // Null leaves that scope alone; an empty list clears it.
    internal suspend fun saveNames(
        document: IndexedText,
        rules: List<NameRule>? = null,
        globalRules: List<NameRule>? = null,
    ) = nameWrites.withLock {
        if (rules != null) document.saveNames(rules)
        if (globalRules != null) root.saveNameRules(globalRules)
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
            val format = BookFormat.of(name) ?: throw UnsupportedBookException()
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
                // A renamed repair source can have a different suffix. Keep the original
                // parser and offsets so that previous reading positions remain meaningful.
                val type = existing?.sourceFormat ?: format
                val encoding = if (existing != null) existing.sourceCharset else forcedEncoding
                val text = importDocument(source, type, encoding)
                if (existing != null) {
                    if (existing.charCount != text.charCount) throw WrongSourceException()
                    val previous = File(root, existing.directory)
                    for (name in listOf(NAME_RULE_FILE, CHAPTER_RULE_FILE)) {
                        val file = File(previous, name)
                        if (file.isFile) file.copyTo(File(staging, name))
                    }
                }
                val book = BookEntity(
                    title = name.dropLast(format.suffix.length + 1).trim().ifEmpty { name },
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

    private suspend fun openDocument(book: BookEntity): IndexedText {
        val document = IndexedText.open(File(root, book.directory), book.charCount)
        if (book.pageCount != null && document.pages?.fixedLayout != true) throw IOException("Missing page index")
        return document
    }

    // Only details and duplicate imports need the full index check. Opening the
    // reader still checks just the endpoints and the blocks it actually reads.
    suspend fun isAvailable(book: BookEntity): Boolean = try {
        openDocument(book).validateIndex()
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
