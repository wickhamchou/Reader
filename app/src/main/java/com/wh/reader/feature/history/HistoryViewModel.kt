package com.wh.reader.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wh.reader.data.database.HistoryRecord
import com.wh.reader.data.repository.AppPreferences
import com.wh.reader.data.repository.BookRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class HistoryState(
    val days: Map<LocalDate, List<HistoryRecord>> = emptyMap(),
    val newestFirst: Boolean = true,
    val latestVisitByBook: Map<Long, Long> = emptyMap(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

internal class HistoryViewModel(
    private val repository: BookRepository,
    private val settings: AppPreferences,
) : ViewModel() {
    private val reload = Channel<Unit>(Channel.CONFLATED)
    val removalFailed = MutableStateFlow(false)

    private val order = settings.state.filterNotNull().map { it.historyNewestFirst }.distinctUntilChanged()
    val history = combine(repository.history, order) { records, newestFirst ->
        val zone = ZoneId.systemDefault()
        // Room returns newest first, before display order and day grouping are applied.
        val latestVisitByBook = buildMap<Long, Long> {
            for (record in records) putIfAbsent(record.book.id, record.id)
        }
        val ordered = if (newestFirst) records else records.asReversed()
        val days = ordered.groupBy {
            Instant.ofEpochMilli(it.book.lastReadTime).atZone(zone).toLocalDate()
        }
        HistoryState(days, newestFirst, latestVisitByBook)
    }.retryWhen { _, _ ->
        emit(HistoryState(failed = true))
        reload.receive()
        emit(HistoryState(loading = true))
        true
    }.flowOn(Dispatchers.Default)
        // Keep quick tab switches smooth without retaining every visit for an entire reading session.
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(replayExpirationMillis = 30_000),
            HistoryState(loading = true),
        )

    fun retry() { reload.trySend(Unit) }

    fun sort(newestFirst: Boolean) {
        settings.update { it.copy(historyNewestFirst = newestFirst) }
    }

    fun remove(recordId: Long?) {
        viewModelScope.launch {
            try {
                if (recordId == null) repository.clearHistory() else repository.removeHistory(recordId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                removalFailed.value = true
            }
        }
    }
}
