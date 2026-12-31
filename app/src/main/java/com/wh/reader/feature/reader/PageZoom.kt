package com.wh.reader.feature.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.roundToInt

/** A common horizontal viewport for every row. LazyColumn owns vertical scrolling, so
 * zoomed pages still participate in continuous scrolling, progress and restoration. */
@Stable
internal class PageZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    private var left by mutableFloatStateOf(0f)
    private var pinchLeft: Float? = null
    var renderScale by mutableFloatStateOf(1f)
        private set

    fun finishGesture() {
        pinchLeft = null
        // Reuse the current bitmap during the gesture; rasterize at most once on release.
        renderScale = scale
    }

    fun transform(width: Int, scroll: Int, focus: Offset, pan: Offset, factor: Float): Int {
        val next = (scale * factor).coerceIn(.5f, 4f)
        val ratio = next / scale
        val gap = width * (1f - next)
        // A narrow spread stays centered. Keep the unclipped pinch origin as it grows
        // through fit-width so recentering each frame doesn't move the focal point.
        val origin = focus.x - (focus.x - (pinchLeft ?: left)) * ratio + pan.x
        left = if (gap >= 0f) gap / 2f else origin.coerceIn(gap, 0f)
        pinchLeft = if (next > scale && (scale < 1f || pinchLeft != null)) origin else null
        scale = next
        // scroll is relative to the first visible row, including a pending remeasure.
        return ((scroll + focus.y) * ratio - focus.y - pan.y).roundToInt()
    }

    fun rowLeft(viewport: Int, rowWidth: Int): Int {
        // The odd page at the end of a spread has only half the usual content width.
        if (rowWidth <= viewport) return (viewport - rowWidth) / 2
        // Map the available horizontal travel proportionally. A clipped half-spread
        // would otherwise get stuck at the edge for the first half of a drag.
        val travel = viewport * (scale - 1f)
        if (travel <= 0f) return 0
        return (left / travel * (rowWidth - viewport)).roundToInt().coerceIn(viewport - rowWidth, 0)
    }
}

internal fun Modifier.pageZoom(list: LazyListState, zoom: PageZoomState): Modifier =
    clipToBounds().pointerInput(list, zoom) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var claimed = false
            var vertical = false
            var pendingLayout: LazyListLayoutInfo? = null
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val fingers = event.changes.count { it.pressed }
                    if (fingers >= 2) {
                        // Claim the second pointer immediately, even before touch slop:
                        // the outer tap observer must not open the controls on release.
                        claimed = true
                    } else if (!claimed && !vertical && fingers == 1 && zoom.scale > 1f) {
                        val finger = event.changes.first { it.pressed }
                        val delta = finger.position - down.position
                        if (!finger.isConsumed && delta.getDistance() > viewConfiguration.touchSlop) {
                            vertical = abs(delta.y) >= abs(delta.x)
                            claimed = !vertical
                        }
                    }
                    if (claimed) {
                        if (fingers > 0 && event.changes.any { it.pressed && it.previousPressed }) {
                            // A short book can be vertically centered. Count its inset once:
                            // more than one pointer event can precede the next list measure.
                            val layout = list.layoutInfo
                            val top = layout.visibleItemsInfo.firstOrNull()?.offset ?: 0
                            val previous = if (layout !== pendingLayout && top > 0) -top
                                else list.firstVisibleItemScrollOffset
                            val next = zoom.transform(
                                size.width, previous, event.calculateCentroid(useCurrent = false),
                                event.calculatePan(), event.calculateZoom(),
                            )
                            if (next != previous) {
                                list.requestScrollToItem(list.firstVisibleItemIndex, next)
                                pendingLayout = layout
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                } while (fingers > 0)
            } finally {
                if (claimed) zoom.finishGesture()
            }
        }
    }
