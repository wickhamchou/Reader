package com.wh.reader.feature.reader

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wh.reader.data.database.ReadingProgress
import com.wh.reader.data.datasource.MAX_NAME_RULES
import com.wh.reader.data.datasource.NameRule
import com.wh.reader.data.repository.BookRepository
import com.wh.reader.data.repository.OpenBook
import com.wh.reader.data.repository.ReadingVisit
import kotlin.math.abs
import kotlin.math.roundToLong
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
    // Fixed pages are indexed directly by the image manifest, without a text window.
    val window: ReadingWindow?,
    val revision: Int,
    val match: Match? = null,
    val viewRevision: Int = 0,
)

internal class ReaderViewModel(
    private val bookId: Long,
    private val repository: BookRepository,
    private val persistence: CoroutineScope,
) : ViewModel() {
    private val current = MutableStateFlow<ReaderPage?>(null)
    val page = current.asStateFlow()
    // Text uses integer UTF-16 offsets. Each fixed page occupies two units; keep
    // sub-unit precision here so a long comic strip can resume partway down.
    private val anchor = MutableStateFlow(0.0)
    val position = anchor.asStateFlow()
    private val pendingSeek = MutableStateFlow<Double?>(null)
    val seekTarget = pendingSeek.asStateFlow()
    val unavailable = MutableStateFlow(false)
    val saveFailed = MutableStateFlow(false)
    private val names = MutableStateFlow<List<NameRule>>(emptyList())
    val replacements = names.asStateFlow()
    private val globalNames = MutableStateFlow<List<NameRule>>(emptyList())
    val globalReplacements = globalNames.asStateFlow()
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
            val (bookRules, globalRules) = repository.loadNames(book.document)
            names.value = bookRules
            globalNames.value = globalRules
            elapsed = book.progress?.totalReadingTime ?: 0L
            loader = if (book.document.pages?.fixedLayout == true) null else WindowLoader(book.document)
            val saved = book.progress
            val offset = saved?.currentPosition?.toDouble() ?: 0.0
            val precise = if (saved != null && book.document.pages?.fixedLayout == true) {
                val fraction = saved.progress.toDouble() * book.document.charCount
                // Ignore float rounding at an exact page boundary.
                if (abs(fraction - offset) < .01) offset else fraction
            } else offset
            show(book, precise, null)
            if (resumed) startTimer()
        }
    }

    fun replaceNames(rules: List<NameRule>, globalRules: List<NameRule>) {
        val document = current.value?.book?.document ?: return
        require(rules.size <= MAX_NAME_RULES && globalRules.size <= MAX_NAME_RULES)
        val bookUpdate = rules.takeUnless { it == names.value }?.toList()
        val globalUpdate = globalRules.takeUnless { it == globalNames.value }?.toList()
        if (bookUpdate == null && globalUpdate == null) return
        if (bookUpdate != null) names.value = bookUpdate
        if (globalUpdate != null) globalNames.value = globalUpdate
        persist { repository.saveNames(document, bookUpdate, globalUpdate) }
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
                pendingSeek.value = null
                current.value = null
                unavailable.value = true
            }
        }
    }

    fun jump(position: Long, keyword: String? = null) {
        val book = current.value?.book ?: return
        pendingSeek.value = null
        jumping = true
        load { show(book, position.toDouble(), keyword, resetView = true) }
    }

    fun seek(fraction: Float) {
        val book = current.value?.book ?: return
        val offset = fraction.coerceIn(0f, 1f).toDouble() * book.document.charCount
        val target = if (book.document.pages?.fixedLayout == true) offset else offset.roundToLong().toDouble()
        val busy = pendingSeek.value != null
        pendingSeek.value = target
        if (busy) return
        // Finish one preview while the thumb moves, then skip directly to the latest
        // target. Restarting every read on every pointer event can starve slow storage.
        load {
            while (true) {
                val next = pendingSeek.value ?: break
                show(book, next, null)
                if (pendingSeek.value == next) {
                    pendingSeek.value = null
                    break
                }
            }
        }
    }

    private suspend fun show(book: OpenBook, position: Double, keyword: String?, resetView: Boolean = false) {
        val target = position.coerceIn(0.0, book.document.charCount.toDouble())
        val window = loader?.let { source ->
            val cached = current.value?.window
            val offset = target.toLong().coerceAtMost(book.document.charCount - 1)
            if (cached != null && cached.contains(offset)) {
                // A jump cancels any pending refill; allow the visible row to request it again.
                requestedBlock = -1
                cached
            } else {
                val block = book.document.blockAt(offset)
                requestedBlock = block
                source.load(block)
            }
        }
        anchor.value = target
        val previous = current.value
        val revision = (previous?.revision ?: 0) + 1
        current.value = ReaderPage(
            book, window, revision,
            match = keyword?.let { Match(target.toLong(), it.length) },
            viewRevision = if (resetView) revision else previous?.viewRevision ?: 0,
        )
        jumping = false
    }

    fun visible(revision: Int, block: Int?, start: Double) {
        val page = current.value ?: return
        if (jumping || pendingSeek.value != null || page.revision != revision) return
        anchor.value = start.coerceIn(0.0, page.book.document.charCount.toDouble())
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
        val position = pendingSeek.value ?: anchor.value
        val progress = ReadingProgress(
            bookId = bookId,
            currentPosition = position.toLong(),
            progress = (position / document.charCount).toFloat(),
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
