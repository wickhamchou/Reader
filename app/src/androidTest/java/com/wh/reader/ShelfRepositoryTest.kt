package com.wh.reader

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.database.ReaderDatabase
import com.wh.reader.data.database.ReadingProgress
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.ShelfRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShelfRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val fixtures = TemporaryFolder(context.cacheDir)

    @Test
    fun multiShelfChangesAreAtomicAndDeletingAShelfKeepsBooksAndProgress() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, ReaderDatabase::class.java)
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3)
            .build()
        try {
            val books = BookRepository(db, context.contentResolver, fixtures.newFolder("books"))
            val shelves = ShelfRepository(db.shelves())
            val a = checkNotNull(shelves.assign(emptySet(), emptyMap(), "在读"))
            val source = fixtures.newFile("初冬.txt").apply { writeText("一夜初雪。") }
            val winter = books.importBook(Uri.fromFile(source), shelfId = a)
            val spring = books.importBook(Uri.fromFile(fixtures.newFile("初春.txt").apply { writeText("春风。") }))
            val ids = setOf(winter, spring)
            val saved = ReadingProgress(winter, 2, .4f, 1234, 4567)
            db.books().saveProgress(saved)
            val b = checkNotNull(shelves.assign(ids, emptyMap(), "待整理"))
            suspend fun members() = shelves.shelves.first().associate { it.shelf.name to it.bookIds.toSet() }
            val initial = mapOf("在读" to setOf(winter), "待整理" to ids)
            assertEquals(initial, members())
            // A conflicting name must roll back the preceding membership edit.
            assertTrue(runCatching { shelves.assign(ids, mapOf(a to false), "  在读  ") }.isFailure)
            assertEquals(initial, members())
            shelves.rename(b, "收藏")
            shelves.assign(ids, mapOf(a to true, b to false))
            assertEquals(mapOf("在读" to ids, "收藏" to emptySet<Long>()), members())
            shelves.remove(a)
            assertEquals(ids, books.books.first().map { it.id }.toSet())
            assertEquals(saved, books.openBook(winter).progress)
            shelves.assign(ids, mapOf(b to true))
            books.remove(setOf(winter))
            assertEquals(mapOf("收藏" to setOf(spring)), members())
            assertTrue(source.exists())
        } finally {
            db.close()
        }
    }
}
