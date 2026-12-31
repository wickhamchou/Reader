package com.wh.reader.data.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "shelves", indices = [Index("name", unique = true)])
data class BookshelfEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
)

@Entity(
    tableName = "shelf_membership",
    primaryKeys = ["shelfId", "bookId"],
    indices = [Index("bookId")],
    foreignKeys = [
        ForeignKey(BookshelfEntity::class, ["id"], ["shelfId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class ShelfMembership(val shelfId: Long, val bookId: Long)

data class ShelfMembers(
    @Embedded val shelf: BookshelfEntity,
    @Relation(parentColumn = "id", entityColumn = "shelfId", entity = ShelfMembership::class, projection = ["bookId"])
    val bookIds: List<Long>,
)

@Dao
interface ShelfDao {
    @Transaction
    @Query("SELECT * FROM shelves ORDER BY id")
    fun observe(): Flow<List<ShelfMembers>>

    @Insert
    suspend fun insert(shelf: BookshelfEntity): Long

    @Query("UPDATE shelves SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String): Int

    @Query("DELETE FROM shelves WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLinks(links: List<ShelfMembership>)

    @Query("DELETE FROM shelf_membership WHERE shelfId = :shelfId AND bookId IN (:bookIds)")
    suspend fun removeLinks(shelfId: Long, bookIds: List<Long>)

    @Transaction
    suspend fun addBooks(shelfId: Long, bookIds: Set<Long>) {
        insertLinks(bookIds.map { ShelfMembership(shelfId, it) })
    }

    // Apply just the edited rows. Mixed memberships in other shelves stay intact.
    @Transaction
    suspend fun assign(bookIds: Set<Long>, changes: Map<Long, Boolean>, newShelf: String?): Long? {
        for ((id, add) in changes) {
            if (add) addBooks(id, bookIds)
            else bookIds.chunked(500).forEach { removeLinks(id, it) }
        }
        if (newShelf == null) return null
        val id = insert(BookshelfEntity(name = newShelf))
        if (bookIds.isNotEmpty()) addBooks(id, bookIds)
        return id
    }
}

fun createShelfTables(db: SupportSQLiteDatabase) {
    db.execSQL("CREATE TABLE shelves (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT COLLATE NOCASE NOT NULL)")
    db.execSQL("CREATE UNIQUE INDEX index_shelves_name ON shelves (name)")
    db.execSQL(
        """
        CREATE TABLE shelf_membership (
            shelfId INTEGER NOT NULL,
            bookId INTEGER NOT NULL,
            PRIMARY KEY(shelfId, bookId),
            FOREIGN KEY(shelfId) REFERENCES shelves(id) ON DELETE CASCADE,
            FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE
        )
        """.trimIndent(),
    )
    db.execSQL("CREATE INDEX index_shelf_membership_bookId ON shelf_membership (bookId)")
}
