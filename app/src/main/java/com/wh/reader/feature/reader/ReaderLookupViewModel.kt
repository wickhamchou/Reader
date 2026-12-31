package com.wh.reader.feature.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wh.reader.data.datasource.Chapter
import com.wh.reader.data.datasource.ChapterRule
import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.SearchPage
import com.wh.reader.data.datasource.chapterRule
import com.wh.reader.data.datasource.saveChapterRule
import com.wh.reader.data.datasource.scanChapters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch

internal const val MATCHES_PER_PAGE = 60
internal const val MAX_QUERY_LENGTH = 256

internal data class ChapterIndex(val rule: ChapterRule?, val entries: List<Chapter>)

internal data class LookupSearch(
    val query: String,
    val offset: Int,
    val page: SearchPage? = null,
    val failed: Boolean = false,
) {
    val term = query.trim()
    val loading = term.isNotEmpty() && !failed && page?.complete != true
    val hasNext = offset <= Int.MAX_VALUE - MATCHES_PER_PAGE &&
        (page?.total ?: 0L) > offset + MATCHES_PER_PAGE
}

internal class ReaderLookupViewModel(
    private val document: IndexedText,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val contents = MutableStateFlow<Result<ChapterIndex>?>(null)
    val chapters = contents.asStateFlow()
    val canEditChapters = document.pages?.fixedLayout != true
    private var chapterJob: Job? = null
    private val results = MutableStateFlow(LookupSearch(saved["query"] ?: "", saved["offset"] ?: 0))
    val search = results.asStateFlow()
    private var searchJob: Job? = null

    // Finish the first scan even when the sheet closes. The result lives only with this reader.
    fun loadChapters() {
        if (chapterJob?.isActive == true || contents.value?.isSuccess == true) return
        contents.value = null
        chapterJob = viewModelScope.launch {
            contents.value = try {
                Result.success(previewChapters(document.chapterRule()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun previewChapters(rule: ChapterRule?) = ChapterIndex(rule, document.scanChapters(rule).last())

    suspend fun applyChapters(index: ChapterIndex) {
        document.saveChapterRule(index.rule)
        contents.value = Result.success(index)
    }

    fun editQuery(query: String) {
        if (query.length > MAX_QUERY_LENGTH || query == results.value.query) return
        saved["query"] = query
        saved["offset"] = 0
        runSearch(LookupSearch(query, 0), debounce = true)
    }

    fun turnPage(forward: Boolean) {
        val state = results.value
        if (forward && !state.hasNext || !forward && state.offset == 0) return
        val offset = state.offset + if (forward) MATCHES_PER_PAGE else -MATCHES_PER_PAGE
        saved["offset"] = offset
        runSearch(LookupSearch(state.query, offset))
    }

    fun resumeSearch() {
        val state = results.value
        if ((state.loading || state.failed) && searchJob?.isActive != true) {
            runSearch(LookupSearch(state.query, state.offset))
        }
    }

    fun stopSearch() {
        searchJob?.cancel()
    }

    private fun runSearch(state: LookupSearch, debounce: Boolean = false) {
        stopSearch()
        results.value = state
        if (state.term.isEmpty()) return
        searchJob = viewModelScope.launch {
            if (debounce) delay(250)
            document.search(state.term, state.offset, MATCHES_PER_PAGE)
                .catch { results.value = state.copy(failed = true) }
                .collect { results.value = state.copy(page = it) }
        }
    }
}
