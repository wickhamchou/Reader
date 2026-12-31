package com.wh.reader.data.database

import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Entity(tableName = "books", indices = [Index("fingerprint", unique = true)])
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceName: String,
    val sourceUri: String,
    val fileSize: Long,
    val fingerprint: String,
    val directory: String,
    val encoding: String,
    val charCount: Long,
    val importTime: Long,
    val preview: String,
)

@Entity(
    tableName = "reading_progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ReadingProgress(
    @PrimaryKey val bookId: Long,
    val currentPosition: Long,
    val progress: Float,
    val totalReadingTime: Long,
    val lastReadTime: Long,
)

/** One row for the lifetime of a reader destination, independent of the resume point. */
@Entity(
    tableName = "reading_history",
    indices = [Index("bookId")],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ReadingHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val openedAt: Long,
    val openedProgress: Float,
    val lastReadTime: Long,
    val progress: Float,
    val duration: Long,
    val closed: Boolean = false,
)

/** A book needs no progress row until it has actually been opened for reading. */
data class Book(
    @Embedded val entry: BookEntity,
    val lastReadTime: Long?,
    val progress: Float,
) {
    val id get() = entry.id
    val title get() = entry.title
    val fingerprint get() = entry.fingerprint
}

/** Do not duplicate the imported file's URI, preview and storage metadata for every visit. */
data class HistoryBook(
    val id: Long,
    val title: String,
    val fingerprint: String,
    val lastReadTime: Long,
    val progress: Float,
)

data class HistoryRecord(
    @ColumnInfo(name = "visitId") val id: Long,
    @Embedded val book: HistoryBook,
    val totalReadingTime: Long,
    val openedAt: Long,
    val openedProgress: Float,
    val duration: Long,
    val closed: Boolean,
)

@Database(
    entities = [
        BookEntity::class, ReadingProgress::class, ReadingHistory::class,
        BookshelfEntity::class, ShelfMembership::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun books(): BookDao
    abstract fun shelves(): ShelfDao

    companion object {
        val MIGRATION_1_2 = Migration(1, 2) { db ->
            db.execSQL(
                """
                CREATE TABLE reading_history (
                    bookId INTEGER NOT NULL PRIMARY KEY,
                    lastReadTime INTEGER NOT NULL,
                    FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
        }

        val MIGRATION_2_3 = Migration(2, 3) { db ->
            // Old history has no opening time. Discard it once, keeping all resume points.
            db.execSQL("DROP TABLE reading_history")
            db.execSQL(
                """
                CREATE TABLE reading_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    bookId INTEGER NOT NULL,
                    openedAt INTEGER NOT NULL,
                    openedProgress REAL NOT NULL,
                    lastReadTime INTEGER NOT NULL,
                    progress REAL NOT NULL,
                    duration INTEGER NOT NULL,
                    closed INTEGER NOT NULL,
                    FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX index_reading_history_bookId ON reading_history (bookId)")
            createShelfTables(db)
        }
    }
}
