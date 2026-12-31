package com.wh.reader

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.database.ReaderDatabase
import com.wh.reader.data.database.ReadingProgress
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.ReadingVisit
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val fixtures = TemporaryFolder(context.cacheDir)
    private val db = Room.inMemoryDatabaseBuilder(context, ReaderDatabase::class.java).build()

    @After
    fun close() = db.close()

    @Test
    fun damagedMiddleIndexCanBeRestoredWithoutLosingTheVisitOrPosition() = runBlocking {
        val root = fixtures.newFolder("books")
        val repo = BookRepository(db, context.contentResolver, root)
        val text = "雨后的河畔，灯火渐明。\n".repeat(3000)
        val uri = Uri.fromFile(fixtures.newFile("河畔.txt").apply { writeText(text) })
        val id = repo.importBook(uri)
        val progress = ReadingProgress(id, text.length / 2L, .5f, 5000, 6000)
        val visit = ReadingVisit(progress)
        repo.saveProgress(progress, visit)
        repo.finishVisit(visit)
        val before = repo.history.first().single()
        val entry = repo.books.first().single().entry
        val original = repo.openBook(id).document
        val block = original.blockAt(progress.currentPosition)
        assertTrue(block > 0 && block < original.blockCount - 1)

        // The size and both endpoints remain identical to the uncorrupted index.
        RandomAccessFile(root.resolve("${entry.directory}/index.bin"), "rw").use {
            it.seek(block * 16L)
            it.writeLong(-1L)
        }
        assertTrue(runCatching { original.read(block) }.exceptionOrNull() is IOException)
        assertFalse(repo.isAvailable(entry))
        assertEquals(id, repo.importBook(uri, expectedFingerprint = entry.fingerprint))
        assertEquals(before, repo.history.first().single())
        val restored = repo.openBook(id)
        assertEquals(progress, restored.progress)
        val page = restored.document.read(restored.document.blockAt(progress.currentPosition))
        assertTrue(text.startsWith(page.text, page.start.toInt()))
        assertTrue(repo.isAvailable(repo.books.first().single().entry))
        assertEquals(1, root.list()!!.size)
    }

    @Test
    fun revokedOrMissingDocumentLeavesNoStagedFilesOrBook() = runBlocking {
        val root = fixtures.newFolder("books")
        val repo = BookRepository(db, ContentResolver.wrap(DeniedDocument()), root)
        val denied = Uri.Builder().scheme("content").authority("test").appendPath("无权限.txt").build()
        val error = runCatching { repo.importBook(denied) }.exceptionOrNull()
        assertTrue(error.toString(), error is SecurityException)
        val missing = Uri.fromFile(fixtures.root.resolve("已移除.txt"))
        val unavailable = runCatching { repo.importBook(missing) }.exceptionOrNull()
        assertTrue(unavailable.toString(), unavailable is FileNotFoundException)
        assertTrue(root.list()!!.isEmpty())
        assertEquals(0, repo.bookCount.first())
    }

    // The picker supplied a readable name, but access expired before the first byte.
    private class DeniedDocument : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = "text/plain"
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?,
        ) = null
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = throw SecurityException("Grant revoked")
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(
            uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?,
        ) = 0
    }
}
