package com.wh.reader

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.repository.Accent
import com.wh.reader.data.repository.AppPreferences
import com.wh.reader.data.repository.AppSettings
import com.wh.reader.data.repository.ShelfSort
import com.wh.reader.data.repository.ThemeMode
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppPreferencesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "prefs-${UUID.randomUUID()}").apply { check(mkdir()) }
    private val file = File(directory, "settings.preferences_pb")

    @After
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun rapidChangesSurviveReopeningAndPreserveReadingPreferences() = runBlocking {
        val readingSize = intPreferencesKey("reading_size")
        val expected = AppSettings(
            grid = false, sort = ShelfSort.Title, showCovers = false,
            mode = ThemeMode.Dark, amoled = true, dynamicColor = false, accent = Accent.Iris,
            historyNewestFirst = false,
            autoScrollSpeed = 74,
        )
        withStore { store, scope ->
            store.edit { it[readingSize] = 23 }
            val preferences = AppPreferences(store, scope)
            val state = preferences.state.filterNotNull()
            assertEquals(AppSettings(), state.first())

            // Don't wait between actions: each change must build on the latest queued edit.
            preferences.update { it.copy(grid = !it.grid) }
            preferences.update { it.copy(mode = ThemeMode.Light) }
            preferences.update { it.copy(sort = ShelfSort.Title) }
            preferences.update { it.copy(dynamicColor = false, accent = Accent.Iris) }
            preferences.update { it.copy(showCovers = false) }
            preferences.update { it.copy(mode = ThemeMode.Dark, amoled = true) }
            preferences.update { it.copy(autoScrollSpeed = 74) }
            preferences.update { it.copy(historyNewestFirst = false) }
            state.first { it == expected }
        }

        // A fresh DataStore must read from disk, not from the previous in-memory state.
        withStore { store, scope ->
            val restored = AppPreferences(store, scope).state.filterNotNull().first()
            assertEquals(expected, restored)
            assertEquals(23, store.data.first()[readingSize])
        }
    }

    private suspend fun withStore(block: suspend (DataStore<Preferences>, CoroutineScope) -> Unit) {
        val job = SupervisorJob()
        val scope = CoroutineScope(Dispatchers.IO + job)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            withTimeout(10_000) { block(store, scope) }
        } finally {
            job.cancelAndJoin()
        }
    }
}
