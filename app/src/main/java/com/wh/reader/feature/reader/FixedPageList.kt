package com.wh.reader.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.wh.reader.data.datasource.formats.BookPages
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * A page occupies two source units (object + newline). Pair from the beginning of the
 * book, independently of the text index, so a window refill cannot rearrange spreads.
 */
@Composable
internal fun FixedPageList(
    page: ReaderPage,
    pages: BookPages,
    doublePage: Boolean,
    model: ReaderViewModel,
    autoScroll: AutoScrollState,
) {
    val length = page.book.document.charCount
    val stride = if (doublePage) 4L else 2L
    val last = ((length - 1) / stride).toInt()
    fun units(start: Long) = minOf(stride, length - start)

    val target = remember(page.revision) { model.position.value }
    val index = (target.toLong() / stride).toInt().coerceAtMost(last)
    val state = remember { LazyListState(index) }
    val zoom = remember { PageZoomState() }
    val heights = remember { mutableStateMapOf<Long, Int>() }
    AutoScrollEffect(state, last * stride, true, autoScroll)

    LazyColumn(
        Modifier.fillMaxSize().testTag("reader-text").pageZoom(state, zoom),
        state = state,
        // Preserve the reader's paper (including background images) around short books.
        verticalArrangement = Arrangement.Center,
    ) {
        items(count = last + 1, key = { it * stride }) { row ->
            val start = row * stride
            DisposableEffect(start) { onDispose { heights.remove(start) } }
            FixedPageRow(
                first = checkNotNull(pages[start]),
                second = if (doublePage) pages[start + 2] else null,
                zoom = zoom,
                modifier = Modifier.fillMaxWidth(),
                doublePage = doublePage,
            ) { heights[start] = it }
        }
    }

    // Seeking in a long page reuses its decoded bitmap and the user's zoom level.
    LaunchedEffect(state, page.revision) {
        val start = index * stride
        val fraction = (target - start) / units(start)
        if (heights[start] == null) state.scrollToItem(index)
        val height = snapshotFlow { heights[start] }.filterNotNull().first()
        state.scrollToItem(index, (height * fraction).roundToInt())

        var initial: Double? = null
        var moved = false
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull() ?: return@snapshotFlow null
            val offset = first.key as Long
            // Placeholder sizes may make a short PDF appear to fit before decoding.
            if (heights[offset] != first.size || (!state.canScrollForward &&
                visible.any { heights[it.key as Long] != it.size })
            ) return@snapshotFlow null
            if (!state.canScrollForward && state.canScrollBackward) length.toDouble()
            else offset + units(offset) * ((-first.offset).coerceAtLeast(0).toDouble() / first.size.coerceAtLeast(1))
        }.filterNotNull().collect { position ->
            if (initial == null) initial = position
            if (position != initial) moved = true
            // A spread at the end can be clamped above the requested page. Preserve
            // the exact saved offset until the reader actually moves.
            model.visible(page.revision, null, if (moved) position else target)
        }
    }
}
