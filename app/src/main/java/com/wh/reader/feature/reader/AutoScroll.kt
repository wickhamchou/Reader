package com.wh.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.core.ui.hapticSteps
import com.wh.reader.data.repository.AppPreferences
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Only speed persists. A backgrounded or reopened book must never advance by itself. */
internal class AutoScrollState(private val settings: AppPreferences) {
    private enum class Mode { Off, Running, Paused, SwipedOut, Finished }
    private var mode by mutableStateOf(Mode.Off)
    val running get() = mode == Mode.Running
    val paused get() = mode == Mode.Paused
    val active get() = running || paused
    val swipedOut get() = mode == Mode.SwipedOut
    val finished get() = mode == Mode.Finished
    // Only the gesture detector and the frame loop use this. A press isn't a pause yet.
    var holdingTouch = false
    var speed by mutableIntStateOf(settings.state.value?.autoScrollSpeed ?: 50)
    // Equal slider distances multiply the speed equally on either side of 30 seconds/screen.
    val secondsPerScreen get() = if (speed == 0) Float.POSITIVE_INFINITY else 30f * 4f.pow((50 - speed) / 50f)

    fun saveSpeed() {
        val value = speed
        settings.update { it.copy(autoScrollSpeed = value) }
    }

    fun start() { mode = Mode.Running }
    fun pause() { if (running) mode = Mode.Paused }
    fun togglePause() {
        if (paused) start() else pause()
    }
    fun stop() { mode = Mode.Off }
    fun exitBySwipe() { if (active) mode = Mode.SwipedOut }
    fun finish() { mode = Mode.Finished }
}

internal fun Modifier.autoScrollGestures(auto: AutoScrollState): Modifier =
    pointerInput(auto) {
        val step = 20.dp.toPx()
        val exitDistance = 80.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!auto.active) return@awaitEachGesture
            val running = auto.running
            val start = auto.speed
            if (running) {
                auto.holdingTouch = true
                down.consume()
            }
            try {
                var horizontal: Boolean? = null
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull()
                    if (change == null || change.id != down.id) {
                        // Leave the second down and the rest of this pinch to the page zoom detector.
                        auto.pause()
                        break
                    }
                    if (change.isConsumed) break
                    val delta = change.position - down.position
                    if (horizontal == null && delta.getDistance() > viewConfiguration.touchSlop) {
                        horizontal = abs(delta.x) > abs(delta.y)
                    }
                    // A paused reader can still scroll the text manually. After a horizontal exit,
                    // keep consuming until release so the same swipe cannot pan or fling the book.
                    if (!change.pressed && horizontal == null &&
                        change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
                    ) {
                        change.consume()
                        // A lifecycle pause or end-of-book event may have happened since first down.
                        if (running == auto.running) auto.togglePause()
                    } else if (horizontal == true) {
                        change.consume()
                        if (abs(delta.x) >= exitDistance) auto.exitBySwipe()
                    } else if (running) {
                        change.consume()
                        if (horizontal == false) {
                            auto.speed = (start - (delta.y / step).toInt()).coerceIn(0, 100)
                            auto.holdingTouch = false
                        }
                    }
                    if (!change.pressed) break
                }
            } finally {
                if (running) auto.holdingTouch = false
            }
            if (auto.speed != start) auto.saveSpeed()
        }
    }

@Composable
internal fun AutoScrollEffect(list: LazyListState, last: Long, lastBlock: Boolean, auto: AutoScrollState) {
    if (!auto.running) return
    val view = LocalView.current
    DisposableEffect(view) {
        val keepOn = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = keepOn }
    }
    LaunchedEffect(list, last, lastBlock, auto.speed == 0) {
        // Do not hold a scroll mutation across frames. Window rebasing uses requestScrollToItem,
        // which cancels a live scroll, and user input must be able to interrupt immediately.
        var previous = withFrameNanos { it }
        while (auto.running) {
            val now = withFrameNanos { it }
            if (!auto.running) break
            if (auto.holdingTouch) {
                // Discard the time spent holding so a release can't jump the page forward.
                previous = now
                continue
            }
            if (list.isScrollInProgress) {
                auto.pause()
                break
            }
            if (!list.canScrollForward) {
                // At a buffer edge the loader will supply a new last key and restart the loop.
                if (lastBlock && list.layoutInfo.visibleItemsInfo.lastOrNull()?.key == last) {
                    auto.finish()
                }
                break
            }
            // Zero holds the page without closing gesture mode or scheduling idle frames.
            if (auto.speed == 0) break
            val seconds = (now - previous).coerceIn(0L, 100_000_000L) / 1_000_000_000f
            previous = now
            list.scrollBy(list.layoutInfo.viewportSize.height * seconds / auto.secondsPerScreen)
        }
    }
}

@Composable
internal fun BoxScope.AutoScrollControls(auto: AutoScrollState) {
    if (auto.running || auto.swipedOut) AutoScrollFeedback(auto)
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = auto.paused,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(motion.fastEffectsSpec()) + slideInVertically(motion.fastSpatialSpec()) { it },
        exit = fadeOut(motion.fastEffectsSpec()) + slideOutVertically(motion.fastSpatialSpec()) { it },
    ) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ReaderOptionGroup(Modifier.widthIn(max = 600.dp)) {
                    ReaderOption {
                        val label = stringResource(R.string.reader_auto_speed)
                        val value = if (auto.speed == 0) stringResource(R.string.reader_auto_zero)
                        else stringResource(R.string.reader_auto_speed_value, auto.secondsPerScreen.roundToInt())
                        val slider = rememberSliderState(value = auto.speed.toFloat(), trackRange = 0f..100f)
                        SliderLabel(label, value)
                        Slider(
                            state = slider,
                            onValueChange = slider.hapticSteps { auto.speed = it },
                            onValueChangeFinished = auto::saveSpeed,
                            modifier = Modifier.semantics { contentDescription = label; stateDescription = value },
                        )
                        Text(
                            stringResource(R.string.reader_auto_gestures),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(
                    Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val inset = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    FilledTonalButton(
                        onClick = hapticClick(auto::stop), modifier = Modifier.weight(1f),
                        shapes = ButtonDefaults.shapes(), contentPadding = inset,
                    ) { Text(stringResource(R.string.reader_auto_stop)) }
                    Button(
                        onClick = hapticClick(auto::start), modifier = Modifier.weight(1f),
                        shapes = ButtonDefaults.shapes(), contentPadding = inset,
                    ) { Text(stringResource(R.string.reader_auto_resume)) }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.AutoScrollFeedback(auto: AutoScrollState) {
    val message = when {
        auto.swipedOut -> stringResource(R.string.reader_auto_exited)
        auto.speed == 0 -> stringResource(R.string.reader_auto_zero_hint)
        else -> stringResource(R.string.reader_auto_percent, auto.speed)
    }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(message) {
        visible = true
        delay(if (auto.running && auto.speed == 0) 3_000L else 1_500L)
        visible = false
    }
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(16.dp),
        enter = fadeIn(motion.fastEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
    ) {
        val colors = MaterialTheme.colorScheme
        Text(
            message,
            Modifier.background(colors.inverseSurface, MaterialTheme.shapes.extraLarge)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            color = colors.inverseOnSurface,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
