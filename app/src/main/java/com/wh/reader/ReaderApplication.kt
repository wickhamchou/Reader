package com.wh.reader

import android.app.Application
import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.wh.reader.data.database.ReaderDatabase
import com.wh.reader.data.repository.AppPreferences
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.ReadingPreferences
import com.wh.reader.data.repository.ShelfRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

private val Context.preferences by preferencesDataStore(
    name = "reader",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class ReaderApplication : Application() {
    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val settings by lazy { AppPreferences(preferences, appScope) }
    internal val reading by lazy { ReadingPreferences(this, preferences, appScope) }
    private val db by lazy {
        Room.databaseBuilder(this, ReaderDatabase::class.java, "reader.db")
            .addMigrations(ReaderDatabase.MIGRATION_1_2, ReaderDatabase.MIGRATION_2_3)
            .build()
    }
    val shelves by lazy { ShelfRepository(db.shelves()) }
    val library by lazy {
        BookRepository(
            db, contentResolver, File(filesDir, "books"),
            onReconcile = reading::reconcile,
            onBooksRemoved = reading::removeBooks,
        )
    }
}
