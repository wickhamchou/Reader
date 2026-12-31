package com.wh.reader.feature.reader

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun Modifier.readerScrollbar(state: ScrollState): Modifier {
    val scope = rememberCoroutineScope()
    return panelScrollbar(state) { fraction ->
        scope.launch { state.scrollTo((fraction * state.maxValue).roundToInt()) }
    }
}

@Composable
internal fun Modifier.readerScrollbar(state: LazyListState): Modifier = panelScrollbar(state) { fraction ->
    // Use the same visible-item estimate as LazyListState's indicator, skipping distant rows.
    val info = state.layoutInfo
    val count = info.totalItemsCount
    if (count > 0) {
        val indicator = state.scrollIndicatorState ?: return@panelScrollbar
        val total = indicator.contentSize
        val offset = (fraction * (total - indicator.viewportSize).coerceAtLeast(0)).roundToInt()
        val pitch = ((total - info.beforeContentPadding - info.afterContentPadding +
            info.mainAxisItemSpacing) / count).coerceAtLeast(1)
        state.requestScrollToItem((offset / pitch).coerceAtMost(count - 1), offset % pitch)
    }
}

private data class Thumb(val top: Float, val height: Float, val travel: Float)

private fun ScrollableState.thumb(height: Float, inset: Float, minimum: Float): Thumb? {
    if (!canScrollBackward && !canScrollForward) return null
    val indicator = scrollIndicatorState ?: return null
    val content = indicator.contentSize
    val viewport = indicator.viewportSize
    val offset = indicator.scrollOffset
    val track = height - 2 * inset
    if (track <= 0 || viewport <= 0 || content <= viewport || content == Int.MAX_VALUE ||
        offset == Int.MAX_VALUE
    ) return null
    val range = content - viewport
    val thumb = (track * viewport / content).coerceIn(minimum.coerceAtMost(track), track)
    val fraction = when {
        !canScrollBackward -> 0f
        !canScrollForward -> 1f
        else -> (offset.toFloat() / range).coerceIn(0f, 1f)
    }
    val travel = track - thumb
    return Thumb(inset + travel * fraction, thumb, travel)
}

@Composable
private fun Modifier.panelScrollbar(state: ScrollableState, seek: (Float) -> Unit): Modifier {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dragging = remember(state) { mutableStateOf(false) }
    return this
        .drawWithContent {
            drawContent()
            val thumb = state.thumb(size.height, 6.dp.toPx(), 28.dp.toPx()) ?: return@drawWithContent
            val active = state.isScrollInProgress || dragging.value
            val width = if (active) 12.dp.toPx() else 9.dp.toPx()
            val x = if (rtl) 3.dp.toPx() else size.width - 3.dp.toPx() - width
            drawRoundRect(
                color = if (active) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.65f),
                topLeft = Offset(x, thumb.top),
                size = Size(width, thumb.height),
                cornerRadius = CornerRadius(width / 2f),
            )
        }
        .pointerInput(state, rtl) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val edge = if (rtl) down.position.x else size.width - down.position.x
                if (edge > 20.dp.toPx()) return@awaitEachGesture
                val inset = 6.dp.toPx()
                val thumb = state.thumb(size.height.toFloat(), inset, 28.dp.toPx()) ?: return@awaitEachGesture
                val grab = down.position.y - thumb.top
                if (grab !in 0f..thumb.height || thumb.travel <= 0) return@awaitEachGesture
                // Leave taps, horizontal sliders and every touch outside the thumb to the panel.
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull() ?: break
                        if (change.id != down.id || !change.pressed || change.isConsumed) break
                        if (!dragging.value) {
                            val delta = change.position - down.position
                            if (abs(delta.x) > viewConfiguration.touchSlop) break
                            if (abs(delta.y) <= viewConfiguration.touchSlop) continue
                            dragging.value = true
                        }
                        change.consume()
                        seek(((change.position.y - grab - inset) / thumb.travel).coerceIn(0f, 1f))
                    }
                } finally {
                    dragging.value = false
                }
            }
        }
}
