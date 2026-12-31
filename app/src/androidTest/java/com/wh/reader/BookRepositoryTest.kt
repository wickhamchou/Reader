package com.wh.reader

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.database.ReaderDatabase
import com.wh.reader.data.database.ReadingProgress
import com.wh.reader.data.datasource.ChapterRule
import com.wh.reader.data.datasource.EmptyTextException
import com.wh.reader.data.datasource.MAX_NAME_RULES
import com.wh.reader.data.datasource.NameRule
import com.wh.reader.data.datasource.UnsupportedBookException
import com.wh.reader.data.datasource.chapterRule
import com.wh.reader.data.datasource.loadNames
import com.wh.reader.data.datasource.saveChapterRule
import com.wh.reader.data.datasource.saveNames
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.DuplicateBookException
import com.wh.reader.data.repository.ReadingVisit
import com.wh.reader.data.repository.WrongSourceException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "book-test-${UUID.randomUUID()}"
    private val sandbox = File(context.cacheDir, name).apply { check(mkdir()) }
    private val root = File(sandbox, "books").apply { check(mkdir()) }
    private var db = openDatabase()
    private var repo = BookRepository(db, context.contentResolver, root)

    private fun openDatabase() =
        Room.databaseBuilder(context, ReaderDatabase::class.java, "$name.db")
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3)
            .build()

    @After
    fun cleanUp() {
        db.close()
        context.deleteDatabase("$name.db")
        sandbox.deleteRecursively()
    }

    @Test
    fun upgradeFromV1KeepsProgressWithoutInventingHistory() = runBlocking {
        checkHistoryUpgrade(1)
    }

    @Test
    fun upgradeFromV2DiscardsOldHistoryButKeepsProgress() = runBlocking {
        checkHistoryUpgrade(2)
    }

    private suspend fun checkHistoryUpgrade(version: Int) {
        db.close()
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val schema = assets.open("${ReaderDatabase::class.java.name}/$version.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("database")
        }
        context.openOrCreateDatabase("$name.db", 0, null).use { old ->
            val entities = schema.getJSONArray("entities")
            repeat(entities.length()) { index ->
                val entity = entities.getJSONObject(index)
                fun create(sql: String) = old.execSQL(sql.replace("\${TABLE_NAME}", entity.getString("tableName")))
                create(entity.getString("createSql"))
                entity.optJSONArray("indices")?.let { indices ->
                    repeat(indices.length()) { create(indices.getJSONObject(it).getString("createSql")) }
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            repeat(setup.length()) { old.execSQL(setup.getString(it)) }
            old.version = schema.getInt("version")
            for (id in 1..2) {
                old.execSQL(
                    "INSERT INTO books VALUES ($id,'书$id','书$id.txt','uri',80,'h$id','dir$id','UTF-8',40,1,'开头')",
                )
            }
            old.execSQL("INSERT INTO reading_progress VALUES (2,10,0.25,8100,4321)")
            if (version == 2) old.execSQL("INSERT INTO reading_history VALUES (2,4321)")
        }
        db = openDatabase()
        repo = BookRepository(db, context.contentResolver, root)
        assertTrue(repo.history.first().isEmpty())
        db.close()
        db = openDatabase()
        repo = BookRepository(db, context.contentResolver, root)
        assertTrue(repo.history.first().isEmpty())
        assertEquals(2, repo.bookCount.first())
        assertEquals(ReadingProgress(2, 10, 0.25f, 8100, 4321), db.books().progress(2))
    }

    @Test
    fun clearingHistoryNeverErasesResumePointsOrRevivesLateCheckpoints() = runBlocking {
        val a = repo.importBook(Uri.fromFile(File(sandbox, "春.txt").apply { writeText("春日迟迟") }))
        val b = repo.importBook(Uri.fromFile(File(sandbox, "夏.txt").apply { writeText("夏山如碧") }))
        val first = ReadingProgress(a, 1, 0.25f, 1000, 3000)
        val second = ReadingProgress(b, 2, 0.5f, 1500, 4000)
        val visit = ReadingVisit(first)
        repo.saveProgress(first, visit)
        repo.saveProgress(second, ReadingVisit(second))
        assertEquals(listOf(b, a), repo.history.first().map { it.book.id })
        val updated = first.copy(currentPosition = 3, progress = 0.75f, totalReadingTime = 3000, lastReadTime = 5000)
        repo.saveProgress(updated, visit)
        repo.rename(a, "春日")
        assertEquals(listOf("春日", "夏"), repo.history.first().map { it.book.title })
        repo.removeHistory(repo.history.first().first().id)
        val last = updated.copy(totalReadingTime = 4000, lastReadTime = 6000)
        repo.saveProgress(last, visit)
        repo.finishVisit(visit)
        assertEquals(b, repo.history.first().single().book.id)
        assertEquals(last, repo.openBook(a).progress)
        repo.clearHistory()
        assertTrue(repo.history.first().isEmpty())
        assertEquals(second, repo.openBook(b).progress)
        assertEquals(2, repo.bookCount.first())
        val reopened = last.copy(lastReadTime = 8000)
        repo.saveProgress(reopened, ReadingVisit(reopened))
        assertEquals(a, repo.history.first().single().book.id)
        repo.remove(setOf(a))
        assertTrue(repo.history.first().isEmpty())
        assertEquals(1, repo.bookCount.first())
    }

    @Test
    fun eachVisitKeepsBothProgressSnapshotsAndOnlyItsOwnDuration() = runBlocking {
        val id = repo.importBook(Uri.fromFile(File(sandbox, "春.txt").apply { writeText("春日迟迟") }))
        val start = ReadingProgress(id, 0, 0f, 0, 1000)
        val end = ReadingProgress(id, 1, .25f, 2000, 8000)
        val first = ReadingVisit(start)
        repo.saveProgress(start, first)
        repo.saveProgress(end, first)
        repo.finishVisit(first)
        val resume = end.copy(lastReadTime = 12000)
        val next = ReadingVisit(resume)
        repo.saveProgress(resume, next)
        repo.saveProgress(ReadingProgress(id, 3, .75f, 5000, 15000), next)
        db.close()
        db = openDatabase()
        repo = BookRepository(db, context.contentResolver, root)
        val visits = repo.history.first()
        assertEquals(2, visits.size)
        val (last, earlier) = visits
        assertTrue(earlier.closed)
        assertEquals(1000L, earlier.openedAt)
        assertEquals(8000L, earlier.book.lastReadTime)
        assertEquals(0f, earlier.openedProgress, 0f)
        assertEquals(.25f, earlier.book.progress, 0f)
        assertEquals(2000L, earlier.duration)
        assertFalse(last.closed)
        assertEquals(.25f, last.openedProgress, 0f)
        assertEquals(.75f, last.book.progress, 0f)
        assertEquals(3000L, last.duration)
        assertEquals(5000L, last.totalReadingTime)
        repo.removeHistory(earlier.id)
        assertEquals(last, repo.history.first().single())
    }

    @Test
    fun importsChineseBooksAndKeepsOriginalsAfterBulkRemoval() = runBlocking {
        val utf8 = "第一章 初见\n窗外下着细雨。"
        val gbk = "第二章 归途\n清晨的阳光洒在山间的小路上。"
        val bytes = gbk.toByteArray(charset("GBK"))
        val first = File(sandbox, "初见.txt").apply { writeText(utf8) }
        val second = File(sandbox, "归途.txt").apply { writeBytes(bytes) }
        val firstId = repo.importBook(Uri.fromFile(first))
        val secondId = repo.importBook(Uri.fromFile(second))
        repo.rename(secondId, "山间归途")

        db.close()
        db = openDatabase()
        repo = BookRepository(db, context.contentResolver, root)
        repo.reconcile()
        val books = repo.books.first().associateBy { it.id }
        assertEquals(setOf(firstId, secondId), books.keys)
        assertEquals("初见", books.getValue(firstId).title)
        assertEquals("山间归途", books.getValue(secondId).title)
        for ((id, text) in mapOf(firstId to utf8, secondId to gbk)) {
            val entry = books.getValue(id).entry
            val dir = File(root, entry.directory)
            assertEquals(text.length.toLong(), entry.charCount)
            assertEquals(text, File(dir, "content.txt").readText())
            assertTrue(File(dir, "index.bin").length() > 0)
        }

        repo.remove(books.keys)
        assertTrue(repo.books.first().isEmpty())
        assertTrue(root.list()!!.isEmpty())
        assertEquals(utf8, first.readText())
        assertArrayEquals(bytes, second.readBytes())
    }

    @Test
    fun sameFilenameDoesNotMergeDifferentBooksOrTheirProgress() = runBlocking {
        val original = File(sandbox, "同名.txt").apply { writeText("初春。\n春回大地。") }
        val first = repo.importBook(Uri.fromFile(original))
        original.writeText("夏至。\n蝉鸣声起。")
        val second = repo.importBook(Uri.fromFile(original))
        assertTrue(original.delete())
        val spring = ReadingProgress(first, 4, 0.5f, 6000, 12000)
        val summer = ReadingProgress(second, 2, 0.25f, 1000, 9000)
        val opening = ReadingProgress(first, 1, 0.125f, 3000, 5000)
        val springVisit = ReadingVisit(opening)
        repo.saveProgress(opening, springVisit)
        assertNull(repo.openBook(second).progress)
        repo.saveProgress(summer, ReadingVisit(summer))
        repo.saveProgress(spring, springVisit)

        db.close()
        db = openDatabase()
        repo = BookRepository(db, context.contentResolver, root)
        val restored = repo.openBook(first)
        assertEquals("同名", restored.title)
        assertEquals("初春。\n春回大地。", restored.document.read(0).text)
        assertEquals(spring, restored.progress)
        val books = repo.books.first().associateBy { it.id }
        assertEquals(2, books.size)
        assertEquals("初春。\n春回大地。", books.getValue(first).entry.preview)
        assertEquals(0.5f, books.getValue(first).progress, 0f)
        assertEquals(12000L, books.getValue(first).lastReadTime)
        val visits = repo.history.first().map { it.book }
        assertEquals(listOf(first, second), visits.map { it.id })
        for (visit in visits) {
            val book = books.getValue(visit.id)
            assertEquals(book.fingerprint, visit.fingerprint)
            assertEquals(book.progress, visit.progress, 0f)
        }

        repo.remove(setOf(first))
        assertNull(db.books().progress(first))
        assertTrue(runCatching { repo.openBook(first) }.exceptionOrNull() is IOException)
        val remaining = repo.openBook(second)
        assertEquals(summer, remaining.progress)
        assertEquals("夏至。\n蝉鸣声起。", remaining.document.read(0).text)
    }

    @Test
    fun rejectedFilesLeaveOnlyTheOriginalImport() = runBlocking {
        val original = File(sandbox, "月色.txt").apply { writeText("今夜月明人尽望。") }
        val duplicate = original.copyTo(File(sandbox, "副本.txt"))
        val blank = File(sandbox, "空白.txt").apply { writeText(" \t\r\n ") }
        val pdf = File(sandbox, "其他.pdf").apply { writeText("%PDF-1.7") }
        val id = repo.importBook(Uri.fromFile(original))
        val book = repo.books.first().single()

        val duplicateError = runCatching { repo.importBook(Uri.fromFile(duplicate)) }.exceptionOrNull()
        assertTrue(duplicateError.toString(), duplicateError is DuplicateBookException)
        val blankError = runCatching { repo.importBook(Uri.fromFile(blank)) }.exceptionOrNull()
        assertTrue(blankError.toString(), blankError is EmptyTextException)
        val pdfError = runCatching { repo.importBook(Uri.fromFile(pdf)) }.exceptionOrNull()
        assertTrue(pdfError.toString(), pdfError is UnsupportedBookException)
        assertEquals(id, repo.books.first().single().id)
        assertEquals(listOf(book.entry.directory), root.list()!!.toList())
        assertEquals(original.readText(), File(root, "${book.entry.directory}/content.txt").readText())
    }

    @Test
    fun nameRulesKeepSeparateScopesAcrossImmediateReopenAndLibraryRestart() = runBlocking {
        val firstId = repo.importBook(Uri.fromFile(File(sandbox, "春.txt").apply { writeText("春日迟迟") }))
        val secondId = repo.importBook(Uri.fromFile(File(sandbox, "夏.txt").apply { writeText("夏山如碧") }))
        val first = repo.openBook(firstId).document
        val second = repo.openBook(secondId).document
        val local = List(MAX_NAME_RULES) { NameRule("春$it", "秋$it", false) }
        val shared = List(MAX_NAME_RULES) { NameRule("日$it\\s", "", true, enabled = it % 2 == 0) }
        repo.saveNames(first, local, emptyList())
        assertTrue(root.listFiles()!!.all { it.isDirectory })
        launch(start = CoroutineStart.UNDISPATCHED) { repo.saveNames(first, globalRules = shared) }
        assertEquals(emptyList<NameRule>() to shared, repo.loadNames(second))

        repo = BookRepository(db, context.contentResolver, root)
        repo.reconcile()
        assertEquals(local to shared, repo.loadNames(repo.openBook(firstId).document))
        repo.remove(setOf(firstId))
        assertEquals(emptyList<NameRule>() to shared, repo.loadNames(second))
        repo.saveNames(second, local)
        repo.saveNames(second, globalRules = emptyList())
        assertEquals(local to emptyList<NameRule>(), repo.loadNames(second))
        assertTrue(root.listFiles()!!.all { it.isDirectory })
    }

    @Test
    fun reimportRepairsMissingCopyWithoutLosingIdentityOrCustomTitle() = runBlocking {
        val source = File(sandbox, "原名.txt").apply { writeText("山中一夜雨，树杪百重泉。") }
        val id = repo.importBook(Uri.fromFile(source))
        repo.rename(id, "山居")
        val entry = repo.books.first().single().entry
        val names = listOf(NameRule("山中", "林间", false))
        val rule = ChapterRule("^山中")
        repo.openBook(id).document.apply {
            saveNames(names)
            saveChapterRule(rule)
        }
        assertTrue(File(root, "${entry.directory}/content.txt").delete())
        val pending = File(root, "pending-${UUID.randomUUID()}").apply { check(mkdir()) }
        File(pending, "source").writeText("中断的导入")

        repo.reconcile()
        assertFalse(pending.exists())
        assertFalse(repo.isAvailable(entry))
        val wrong = File(sandbox, "另一本.txt").apply { writeText("这不是原来的正文。") }
        val mismatch = runCatching {
            repo.importBook(Uri.fromFile(wrong), expectedFingerprint = entry.fingerprint)
        }.exceptionOrNull()
        assertTrue(mismatch.toString(), mismatch is WrongSourceException)
        assertEquals(entry, repo.books.first().single().entry)
        val replacement = source.copyTo(File(sandbox, "重选.txt"))
        val uri = Uri.fromFile(replacement)
        assertEquals(id, repo.importBook(uri, expectedFingerprint = entry.fingerprint))
        val restored = repo.books.first().single()
        assertEquals(id, restored.id)
        assertEquals("山居", restored.title)
        assertEquals(replacement.name, restored.entry.sourceName)
        assertEquals(uri.toString(), restored.entry.sourceUri)
        assertTrue(repo.isAvailable(restored.entry))
        val repaired = repo.openBook(id).document
        assertEquals(names, repaired.loadNames())
        assertEquals(rule, repaired.chapterRule())
        assertEquals(listOf(restored.entry.directory), root.list()!!.toList())
        assertEquals(source.readText(), File(root, "${restored.entry.directory}/content.txt").readText())
    }

    @Test
    fun repairingRenamedMarkdownPreservesTheParserAndExplicitCharset() = runBlocking {
        val source = File(sandbox, "江畔.md").apply {
            writeBytes("# 渡口\n\n**归来**".toByteArray(charset("GB18030")))
        }
        val id = repo.importBook(Uri.fromFile(source), forcedEncoding = "GB18030")
        val copy = source.copyTo(File(sandbox, "备份.txt"))
        repeat(2) {
            val entry = repo.books.first().single().entry
            assertTrue(File(root, "${entry.directory}/index.bin").delete())
            assertEquals(id, repo.importBook(Uri.fromFile(copy), expectedFingerprint = entry.fingerprint))
            assertEquals("渡口\n归来\n", repo.openBook(id).document.read(0).text)
        }
    }

    @Test
    fun repairAcceptsOriginalWhenNonemptyContentOrIndexWasTruncated() = runBlocking {
        val text = "雨过天晴。\r\n".repeat(3000)
        val source = File(sandbox, "雨后.txt").apply { writeBytes(text.toByteArray(charset("GBK"))) }
        val uri = Uri.fromFile(source)
        val id = repo.importBook(uri)
        for (fileName in listOf("content.txt", "index.bin")) {
            val entry = repo.books.first().single().entry
            assertTrue(repo.isAvailable(entry))
            val damaged = File(root, "${entry.directory}/$fileName")
            RandomAccessFile(damaged, "rw").use {
                assertTrue(it.length() > 32)
                it.setLength(32)
            }
            assertFalse(repo.isAvailable(entry))
            assertEquals(id, repo.importBook(uri, expectedFingerprint = entry.fingerprint))
            val repaired = repo.books.first().single().entry
            assertTrue(repo.isAvailable(repaired))
            assertEquals(text.replace("\r\n", "\n"), File(root, "${repaired.directory}/content.txt").readText())
        }
    }

    @Test
    fun longUnbrokenLineHasMultipleBlocksAndAnIndexReachingEof() = runBlocking {
        val source = File(sandbox, "长行.txt")
        val chunk = "海上生明月，天涯共此时。".repeat(256)
        source.bufferedWriter().use { writer -> repeat(128) { writer.write(chunk) } }
        repo.importBook(Uri.fromFile(source))
        val entry = repo.books.first().single().entry
        val dir = File(root, entry.directory)
        assertEquals(chunk.length * 128L, entry.charCount)
        assertEquals(source.length(), File(dir, "content.txt").length())
        RandomAccessFile(File(dir, "index.bin"), "r").use { index ->
            // Each entry is a pair of character and byte offsets, including the start and EOF.
            assertTrue(index.length() > 32)
            index.seek(index.length() - 16)
            assertEquals(entry.charCount, index.readLong())
            assertEquals(source.length(), index.readLong())
        }
    }
}
