package com.wh.reader.feature.reader

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wh.reader.data.database.ReadingProgress
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.OpenBook
import com.wh.reader.data.repository.ReadingVisit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class Match(val start: Long, val length: Int)

internal data class ReaderPage(
    val book: OpenBook,
    val window: ReadingWindow,
    val revision: Int,
    val match: Match? = null,
)

internal class ReaderViewModel(
    private val bookId: Long,
    private val repository: BookRepository,
    private val persistence: CoroutineScope,
) : ViewModel() {
    private val current = MutableStateFlow<ReaderPage?>(null)
    val page = current.asStateFlow()
    private val anchor = MutableStateFlow(0L)
    val position = anchor.asStateFlow()
    val unavailable = MutableStateFlow(false)
    val saveFailed = MutableStateFlow(false)
    private var loader: WindowLoader? = null
    private var loading: Job? = null
    private var requestedBlock = -1
    private var jumping = false
    private var resumed = false
    private var timer: Job? = null
    private var startedAt = 0L
    private var elapsed = 0L
    private var visit: ReadingVisit? = null

    init { open() }

    fun open() {
        unavailable.value = false
        load {
            val book = repository.openBook(bookId)
            elapsed = book.progress?.totalReadingTime ?: 0L
            loader = WindowLoader(book.document)
            show(book, book.progress?.currentPosition ?: 0L, null)
            if (resumed) startTimer()
        }
    }

    private fun load(operation: suspend () -> Unit) {
        loading?.cancel()
        loading = viewModelScope.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stopTimer()
                current.value = null
                unavailable.value = true
            }
        }
    }

    fun jump(position: Long, keyword: String? = null) {
        val book = current.value?.book ?: return
        jumping = true
        load { show(book, position, keyword) }
    }

    private suspend fun show(book: OpenBook, position: Long, keyword: String?) {
        val target = position.coerceIn(0L, book.document.charCount)
        val block = book.document.blockAt(target)
        val window = checkNotNull(loader).load(block)
        requestedBlock = block
        anchor.value = target
        current.value = ReaderPage(book, window, (current.value?.revision ?: 0) + 1, keyword?.let {
            Match(target, it.length)
        })
        jumping = false
    }

    fun visible(revision: Int, block: Int?, start: Long) {
        val page = current.value ?: return
        if (jumping || page.revision != revision) return
        anchor.value = start.coerceIn(0L, page.book.document.charCount)
        if (block == null || requestedBlock == block) return
        requestedBlock = block
        load {
            val next = checkNotNull(loader).load(block)
            current.value = page.copy(window = next)
        }
    }

    fun resume() {
        resumed = true
        if (current.value != null) startTimer()
    }

    fun pause() {
        resumed = false
        stopTimer()
    }

    private fun startTimer() {
        if (timer != null) return
        startedAt = SystemClock.elapsedRealtime()
        // Count a visit only once the first readable window is on screen.
        checkpoint()
        timer = viewModelScope.launch {
            while (true) {
                delay(5_000)
                checkpoint()
            }
        }
    }

    private fun stopTimer() {
        if (timer == null) return
        timer?.cancel()
        timer = null
        checkpoint()
    }

    private fun checkpoint() {
        val document = current.value?.book?.document ?: return
        val now = SystemClock.elapsedRealtime()
        elapsed += now - startedAt
        startedAt = now
        val progress = ReadingProgress(
            bookId = bookId,
            currentPosition = anchor.value,
            progress = (anchor.value.toDouble() / document.charCount).toFloat(),
            totalReadingTime = elapsed,
            lastReadTime = System.currentTimeMillis(),
        )
        val session = visit ?: ReadingVisit(progress).also { visit = it }
        persist { repository.saveProgress(progress, session) }
    }

    override fun onCleared() {
        // Only leaving the reader ends the visit. Rotation and document pickers merely pause it.
        stopTimer()
        visit?.let { session -> persist { repository.finishVisit(session) } }
    }

    private fun persist(write: suspend () -> Unit) {
        // Queue in order before navigation can reopen the same book. Only the write may outlive us.
        persistence.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                saveFailed.value = true
            }
        }
    }
}
