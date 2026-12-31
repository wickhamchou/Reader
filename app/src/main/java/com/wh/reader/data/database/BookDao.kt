package com.wh.reader.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class StoredBook(val id: Long, val directory: String)

@Dao
interface BookDao {
    @Query(
        """
        SELECT books.*, lastReadTime, COALESCE(progress, 0.0) AS progress
        FROM books LEFT JOIN reading_progress ON books.id = reading_progress.bookId
        ORDER BY importTime DESC, id DESC
        """,
    )
    fun observe(): Flow<List<Book>>

    @Query("SELECT COUNT(*) FROM books")
    fun observeCount(): Flow<Int>

    @Query(
        """
        SELECT h.id AS visitId, books.id, books.title, books.fingerprint,
               h.lastReadTime, h.progress, p.totalReadingTime, h.openedAt,
               h.openedProgress, h.duration, h.closed
        FROM reading_history h
        JOIN books ON books.id = h.bookId
        JOIN reading_progress p ON p.bookId = h.bookId
        ORDER BY h.lastReadTime DESC, h.id DESC
        """,
    )
    fun observeHistory(): Flow<List<HistoryRecord>>

    @Query("SELECT * FROM books WHERE fingerprint = :fingerprint")
    suspend fun find(fingerprint: String): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun book(id: Long): BookEntity?

    @Query("SELECT * FROM reading_progress WHERE bookId = :id")
    suspend fun progress(id: Long): ReadingProgress?

    @Upsert
    suspend fun saveProgress(progress: ReadingProgress)

    @Insert
    suspend fun insertVisit(history: ReadingHistory): Long

    // Never re-insert a visit removed while the final checkpoint was in flight.
    @Query(
        """
        UPDATE reading_history SET lastReadTime = :time, progress = :progress, duration = :duration
        WHERE id = :visitId AND bookId = :bookId AND closed = 0
        """,
    )
    suspend fun updateVisit(visitId: Long, bookId: Long, time: Long, progress: Float, duration: Long)

    @Query("UPDATE reading_history SET closed = 1 WHERE id = :visitId")
    suspend fun closeVisit(visitId: Long)

    @Query("DELETE FROM reading_history WHERE id = :visitId")
    suspend fun removeHistory(visitId: Long)

    @Query("DELETE FROM reading_history")
    suspend fun clearHistory()

    @Query("SELECT id, directory FROM books")
    suspend fun storedBooks(): List<StoredBook>

    @Insert
    suspend fun insert(book: BookEntity): Long

    @Query("UPDATE books SET title = :title WHERE id = :id")
    suspend fun rename(id: Long, title: String): Int

    @Query("UPDATE books SET directory = :directory, sourceUri = :uri, sourceName = :sourceName WHERE id = :id")
    suspend fun relink(id: Long, directory: String, uri: String, sourceName: String)

    @Query("SELECT directory FROM books WHERE id IN (:ids)")
    suspend fun directoriesFor(ids: List<Long>): List<String>

    @Query("DELETE FROM books WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Transaction
    suspend fun remove(ids: Set<Long>): List<String> =
        ids.chunked(500).flatMap { batch ->
            val directories = directoriesFor(batch)
            delete(batch)
            directories
        }
}
