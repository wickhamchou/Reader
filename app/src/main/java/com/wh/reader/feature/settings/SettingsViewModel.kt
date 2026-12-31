package com.wh.reader.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wh.reader.data.repository.AppPreferences
import com.wh.reader.data.repository.AppSettings
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.CacheRepository
import com.wh.reader.data.repository.LicenseRepository
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class CacheInfo(
    val bytes: Long? = null,
    val busy: Boolean = false,
    val failed: Boolean = false,
    val released: Long? = null,
)

internal class SettingsViewModel(
    private val preferences: AppPreferences,
    books: BookRepository,
    private val cache: CacheRepository,
    licenses: LicenseRepository,
) : ViewModel() {
    val settings = preferences.state
    val bookCount = books.bookCount.catch { emit(-1) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
    val libraryLicenses = flow { emit(licenses.readLicenses()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)
    val cacheInfo = MutableStateFlow(CacheInfo())
    private var cacheJob: Job? = null

    fun update(transform: (AppSettings) -> AppSettings) = preferences.update(transform)

    fun refreshCache(clear: Boolean = false) {
        if (cacheJob?.isActive == true) return
        cacheJob = viewModelScope.launch {
            cacheInfo.value = CacheInfo(busy = true)
            cacheInfo.value = try {
                val released = if (clear) cache.clear() else null
                CacheInfo(bytes = cache.sizeBytes(), released = released)
            } catch (_: IOException) {
                CacheInfo(failed = true)
            }
        }
    }
}
