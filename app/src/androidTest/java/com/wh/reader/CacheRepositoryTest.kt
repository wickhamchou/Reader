package com.wh.reader

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.repository.CacheRepository
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CacheRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val fixtures = TemporaryFolder(context.cacheDir)

    @Test
    fun clearsOnlyUnlockedCacheFilesWithoutFollowingLinks() = runBlocking {
        val cache = fixtures.newFolder("cache")
        val repository = CacheRepository(object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = cache
        })
        val privateBooks = fixtures.newFolder("files", "books")
        val book = File(privateBooks, "content.txt").apply { writeText("保留正文") }
        val previews = File(cache, "previews").apply { check(mkdir()) }
        val preview = File(previews, "thumbnail").apply { writeBytes(ByteArray(256)) }
        val temporary = File(cache, "previous.tmp").apply { writeBytes(ByteArray(123)) }
        val active = File(cache, "active.tmp").apply { writeBytes(ByteArray(42)) }
        Files.createSymbolicLink(File(previews, "books").toPath(), privateBooks.toPath())
        Files.createSymbolicLink(File(cache, "source").toPath(), book.toPath())

        RandomAccessFile(active, "rw").use { writer ->
            writer.channel.lock().use {
                assertEquals(379L, repository.sizeBytes())
                assertTrue(preview.exists())
                assertEquals(379L, repository.clear())
                assertFalse(preview.exists())
                assertFalse(temporary.exists())
                assertTrue(active.exists())
            }
        }
        assertEquals(42L, repository.clear())
        assertEquals(0L, repository.sizeBytes())
        assertEquals(0L, repository.clear())
        assertTrue(previews.isDirectory)
        assertEquals("保留正文", book.readText())
    }
}
