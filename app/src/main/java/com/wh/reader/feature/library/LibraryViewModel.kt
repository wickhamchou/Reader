package com.wh.reader.feature.library

import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wh.reader.R
import com.wh.reader.data.database.Book
import com.wh.reader.data.datasource.EmptyTextException
import com.wh.reader.data.datasource.InvalidTextException
import com.wh.reader.data.datasource.UnsupportedBookException
import com.wh.reader.data.repository.AppPreferences
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.DuplicateBookException
import com.wh.reader.data.repository.ShelfRepository
import com.wh.reader.data.repository.ShelfSort
import com.wh.reader.data.repository.WrongSourceException
import java.io.FileNotFoundException
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ShelfPage(
    val id: Long = 0,
    val name: String = "",
    val books: List<Book> = emptyList(),
)

data class Shelf(
    val pages: List<ShelfPage> = listOf(ShelfPage()),
    val total: Int = 0,
    val order: ShelfSort = ShelfSort.Imported,
    val grid: Boolean = true,
    val showCovers: Boolean = true,
    val search: String? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
)

data class ImportProgress(val number: Int, val total: Int, val name: String = "")
data class ImportFailure(val name: String, val reason: Int)
data class ImportReport(val count: Int, val failures: List<ImportFailure>, val restoring: Boolean)

internal class LibraryViewModel(
    private val repository: BookRepository,
    private val shelves: ShelfRepository,
    private val settings: AppPreferences,
    savedState: SavedStateHandle,
) : ViewModel() {
    val query = savedState.getMutableStateFlow<String?>("search", null)
    private val selection = MutableStateFlow(emptySet<Long>())
    val selected = selection.asStateFlow()
    val newShelfId = MutableStateFlow<Long?>(null)
    private var importJob: Job? = null
    private val progress = MutableStateFlow<ImportProgress?>(null)
    val importing = progress.asStateFlow()
    val report = MutableStateFlow<ImportReport?>(null)
    val error = MutableStateFlow<Int?>(null)
    private val reload = Channel<Unit>(Channel.CONFLATED)
    private var reconciled = false

    // A layout or theme change shouldn't re-run the title collator.
    private val preferences = settings.state.filterNotNull()
    private val sort = preferences.map { it.sort }.distinctUntilChanged()
    private val layout = preferences.map { it.grid to it.showCovers }.distinctUntilChanged()
    private val sorted = combine(repository.books, sort) { all, order ->
        val books = when (order) {
            ShelfSort.Imported -> all // Already ordered by Room.
            ShelfSort.Recent -> all.sortedByDescending { it.lastReadTime }
            ShelfSort.Title -> {
                val collator = Collator.getInstance(Locale.CHINA)
                all.sortedWith { a, b -> collator.compare(a.title, b.title) }
            }
        }
        order to books
    }
    val shelf = combine(sorted, query, layout, shelves.shelves) { (order, all), search, (grid, showCovers), groups ->
        val term = search.orEmpty().trim()
        val visible = if (term.isEmpty()) all else all.filter { it.title.contains(term, true) }
        // Reuse each Book instance. Only the ordered references vary between tabs.
        val pages = buildList {
            add(ShelfPage(books = visible))
            if (groups.isNotEmpty()) {
                val orderById = visible.withIndex().associate { it.value.id to it.index }
                groups.forEach { (group, ids) ->
                    val books = ids.mapNotNull(orderById::get).sorted().map(visible::get)
                    add(ShelfPage(group.id, group.name, books))
                }
            }
        }
        Shelf(
            pages = pages, total = all.size, order = order, search = search,
            grid = grid, showCovers = showCovers,
        )
    }.onStart {
        // A new subscription after reading needs fresh progress, not another directory sweep.
        if (!reconciled) {
            repository.reconcile()
            reconciled = true
        }
    }
        .retryWhen { _, _ ->
            emit(Shelf(failed = true))
            reload.receive()
            emit(Shelf(loading = true))
            true
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            // Stop observing and sorting the whole library during periodic reader checkpoints.
            viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 500),
            Shelf(loading = true, order = settings.state.value?.sort ?: ShelfSort.Imported, search = query.value),
        )

    fun toggleLayout() {
        settings.update { it.copy(grid = !it.grid) }
    }

    fun sortBy(order: ShelfSort) {
        settings.update { it.copy(sort = order) }
    }

    fun retry() { reload.trySend(Unit) }

    fun toggle(id: Long) {
        val ids = selected.value
        selection.value = if (id in ids) ids - id else ids + id
    }

    fun clearSelection() { selection.value = emptySet() }

    fun selectAll(page: ShelfPage) { selection.value = page.books.mapTo(mutableSetOf()) { it.id } }

    fun assign(ids: Set<Long>, changes: Map<Long, Boolean>, name: String?) = change {
        val created = shelves.assign(ids, changes, name)
        clearSelection()
        if (created != null) newShelfId.value = created
    }

    fun renameShelf(id: Long, name: String) = change { shelves.rename(id, name) }

    fun removeShelf(id: Long) = change { shelves.remove(id) }

    suspend fun available(book: Book) = repository.isAvailable(book.entry)

    fun rename(id: Long, title: String) = change { repository.rename(id, title) }

    fun remove(ids: Set<Long>) = change {
        repository.remove(ids)
        clearSelection()
        query.value = null
    }

    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = R.string.library_change_error
            }
        }
    }

    fun importFiles(uris: List<Uri>, encoding: String?, expectedFingerprint: String?, shelfId: Long? = null) {
        if (uris.isEmpty() || importing.value != null) return
        query.value = null
        report.value = null
        importJob = viewModelScope.launch {
            val failures = mutableListOf<ImportFailure>()
            try {
                uris.forEachIndexed { index, uri ->
                    ensureActive()
                    val step = ImportProgress(index + 1, uris.size)
                    progress.value = step
                    var name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
                    try {
                        repository.importBook(uri, encoding, expectedFingerprint, shelfId = shelfId) {
                            name = it
                            progress.value = step.copy(name = name)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures += ImportFailure(name, e.reason())
                    }
                }
                report.value = ImportReport(uris.size - failures.size, failures, expectedFingerprint != null)
            } finally {
                progress.value = null
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }
}

private fun Exception.reason(): Int = when {
    this is EmptyTextException -> R.string.import_empty
    this is InvalidTextException -> R.string.import_invalid
    this is UnsupportedBookException -> R.string.import_unsupported
    this is DuplicateBookException -> R.string.import_duplicate
    this is WrongSourceException -> R.string.import_mismatch
    this is SecurityException -> R.string.import_denied
    this is FileNotFoundException -> R.string.import_missing
    this is SQLiteFullException || generateSequence<Throwable>(this) { it.cause }.any {
        (it as? ErrnoException)?.errno == OsConstants.ENOSPC ||
            it.message?.contains("ENOSPC") == true
    } -> R.string.import_no_space
    else -> R.string.import_error
}
