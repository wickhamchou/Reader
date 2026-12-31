package com.wh.reader.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ThemeMode { System, Light, Dark }
enum class Accent { Jade, Iris, Rose, Ocean }

data class AppSettings(
    val mode: ThemeMode = ThemeMode.System,
    val amoled: Boolean = false,
    val dynamicColor: Boolean = true,
    val accent: Accent = Accent.Jade,
    val grid: Boolean = true,
    val sort: ShelfSort = ShelfSort.Imported,
    val showCovers: Boolean = true,
    val historyNewestFirst: Boolean = true,
    val autoScrollSpeed: Int = 50,
)

private object Keys {
    val mode = stringPreferencesKey("app.mode")
    val amoled = booleanPreferencesKey("app.amoled")
    val dynamicColor = booleanPreferencesKey("app.dynamicColor")
    val accent = stringPreferencesKey("app.accent")
    val grid = booleanPreferencesKey("shelf.grid")
    val sort = stringPreferencesKey("shelf.sort")
    val covers = booleanPreferencesKey("shelf.covers")
    val newest = booleanPreferencesKey("history.newest")
    val autoScrollSpeed = intPreferencesKey("reader.autoScrollSpeed")
}

private fun Preferences.settings(): AppSettings = AppSettings(
    mode = ThemeMode.entries.find { it.name == this[Keys.mode] } ?: ThemeMode.System,
    amoled = this[Keys.amoled] ?: false,
    dynamicColor = this[Keys.dynamicColor] ?: true,
    accent = Accent.entries.find { it.name == this[Keys.accent] } ?: Accent.Jade,
    grid = this[Keys.grid] ?: true,
    sort = ShelfSort.entries.find { it.name == this[Keys.sort] } ?: ShelfSort.Imported,
    showCovers = this[Keys.covers] ?: true,
    historyNewestFirst = this[Keys.newest] ?: true,
    autoScrollSpeed = this[Keys.autoScrollSpeed]?.coerceIn(0, 100) ?: 50,
)

class AppPreferences(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
) {
    val failed = MutableStateFlow(false)
    val state = store.data.map { it.settings() }
        .retryWhen { error, attempt ->
            if (error !is IOException) return@retryWhen false
            if (attempt == 0L) {
                emit(AppSettings())
                failed.value = true
            }
            delay(3_000)
            true
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    // Always transform the latest persisted snapshot, even for rapid taps from different tabs.
    fun update(transform: (AppSettings) -> AppSettings) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                store.edit { values ->
                    val next = transform(values.settings())
                    values[Keys.mode] = next.mode.name
                    values[Keys.amoled] = next.amoled
                    values[Keys.dynamicColor] = next.dynamicColor
                    values[Keys.accent] = next.accent.name
                    values[Keys.grid] = next.grid
                    values[Keys.sort] = next.sort.name
                    values[Keys.covers] = next.showCovers
                    values[Keys.newest] = next.historyNewestFirst
                    values[Keys.autoScrollSpeed] = next.autoScrollSpeed
                }
            } catch (_: IOException) {
                failed.value = true
            }
        }
    }
}
