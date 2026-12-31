package com.wh.reader.feature.reader

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick
import kotlin.math.roundToInt

internal enum class ReaderPanel { Chapters, Search, Style, Names }

@Composable
internal fun BoxScope.ReaderControls(
    title: String,
    count: Long,
    model: ReaderViewModel,
    visible: Boolean,
    onBack: () -> Unit,
    hasText: Boolean,
    onPanel: (ReaderPanel) -> Unit,
    onDismiss: () -> Unit,
    onAutoScroll: () -> Unit,
    styleContent: @Composable (LayoutPreview) -> Unit,
) {
    val preview = remember { LayoutPreview() }
    val colors = MaterialTheme.colorScheme
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val slide = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopCenter),
        enter = fadeIn(fade) + slideInVertically(slide) { -it },
        exit = fadeOut(fade) + slideOutVertically(slide) { -it },
    ) {
        Surface(modifier = Modifier.previewPanel(preview), color = colors.surfaceContainer, contentColor = colors.onSurface) {
            Row(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = hapticClick(onBack)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.reader_back))
                }
                Text(
                    title, Modifier.weight(1f).padding(horizontal = 8.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge,
                )
                if (hasText) ReaderMoreMenu(onPanel, onDismiss)
            }
        }
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(fade) + slideInVertically(slide) { it },
        exit = fadeOut(fade) + slideOutVertically(slide) { it },
    ) {
        Surface(modifier = Modifier.previewPanel(preview), color = colors.surfaceContainerLow) {
            // Both the progress label and the action row grow with the system font.
            val type = MaterialTheme.typography
            val extra = with(LocalDensity.current) {
                (type.titleSmall.lineHeight.toDp() + type.labelLarge.lineHeight.toDp() - 40.dp)
                    .coerceAtLeast(0.dp)
            }
            ResizableReaderPanel(initialFraction = 0f, minimumHeight = 200.dp + extra) {
                ProgressSlider(model, count)
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                    if (maxHeight > 72.dp + extra) {
                        styleContent(preview)
                    } else {
                        CompactActions(onPanel, onAutoScroll)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderMoreMenu(onPanel: (ReaderPanel) -> Unit, onDismiss: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    fun open(panel: ReaderPanel) {
        expanded = false
        onPanel(panel)
    }
    Box {
        IconButton(onClick = hapticClick { expanded = true }) {
            Icon(painterResource(R.drawable.ic_book_more), stringResource(R.string.reader_more))
        }
        DropdownMenuPopup(expanded = expanded, onDismissRequest = {
            expanded = false
            onDismiss()
        }) {
            BackHandler(enabled = expanded) { expanded = false }
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                DropdownMenuItem(
                    onClick = hapticClick { open(ReaderPanel.Search) },
                    shape = MenuDefaults.leadingItemShape,
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    text = { Text(stringResource(R.string.reader_search)) },
                )
                DropdownMenuItem(
                    onClick = hapticClick { open(ReaderPanel.Names) },
                    shape = MenuDefaults.trailingItemShape,
                    leadingIcon = { Icon(painterResource(R.drawable.ic_name_replace), null) },
                    text = { Text(stringResource(R.string.reader_name_replace)) },
                )
            }
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.CompactActions(onPanel: (ReaderPanel) -> Unit, onAutoScroll: () -> Unit) {
    val em = with(LocalDensity.current) { 14.sp.toDp() }
    // Allow for both outer insets and the two gaps before fitting the longest label.
    val cell = (maxWidth - 48.dp) / 3
    val icons = cell >= 44.dp + em * 4
    val short = cell < 18.dp + em * 4
    val inset = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    val autoLabel = stringResource(R.string.reader_auto_scroll)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(
            onClick = hapticClick { onPanel(ReaderPanel.Chapters) }, modifier = Modifier.weight(1f),
            shapes = ButtonDefaults.shapes(), contentPadding = inset,
        ) {
            if (icons) ActionIcon(R.drawable.ic_reader_contents)
            Text(stringResource(R.string.reader_lookup_chapters))
        }
        FilledTonalButton(
            onClick = hapticClick { onPanel(ReaderPanel.Style) }, modifier = Modifier.weight(1f),
            shapes = ButtonDefaults.shapes(), contentPadding = inset,
        ) {
            if (icons) ActionIcon(R.drawable.ic_reader_type)
            Text(stringResource(R.string.reading_layout_tab))
        }
        FilledTonalButton(
            onClick = hapticClick(onAutoScroll),
            modifier = Modifier.weight(1f)
                .semantics { if (short) contentDescription = autoLabel },
            shapes = ButtonDefaults.shapes(), contentPadding = inset,
        ) {
            if (icons) ActionIcon(R.drawable.ic_auto_scroll)
            Text(if (short) stringResource(R.string.reader_auto_short) else autoLabel)
        }
    }
}

@Composable
private fun ActionIcon(icon: Int) {
    Icon(painterResource(icon), null, Modifier.size(20.dp))
    Spacer(Modifier.width(6.dp))
}

@Composable
private fun ProgressSlider(model: ReaderViewModel, count: Long) {
    val position by model.position.collectAsStateWithLifecycle()
    val pending by model.seekTarget.collectAsStateWithLifecycle()
    val label = stringResource(R.string.reader_progress)
    val fraction = ((pending ?: position) / count).toFloat()
    val slider = rememberSliderState(value = fraction)
    val feedback = LocalHapticFeedback.current
    val ticks = remember { ProgressTicks() }
    var dragging by remember { mutableStateOf(false) }
    SideEffect { if (!dragging) slider.value = fraction }
    val display = stringResource(R.string.reader_lookup_percent, slider.value * 100.0)
    ReaderOptionGroup(Modifier.padding(horizontal = 16.dp)) {
        ReaderOption {
            SliderLabel(label, display)
            Slider(
                state = slider,
                onValueChange = {
                    if (ticks.move(slider.value, it, SystemClock.uptimeMillis())) {
                        feedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    }
                    dragging = true
                    slider.value = it
                    model.seek(it)
                },
                onValueChangeFinished = {
                    ticks.reset()
                    dragging = false
                },
                modifier = Modifier.semantics {
                    contentDescription = label
                    stateDescription = display
                },
            )
        }
    }
}

/** One pulse per displayed tenth of a percent at most. Never queue skipped pulses. */
internal class ProgressTicks {
    private var nextTick = 0L

    fun move(from: Float, to: Float, nowMillis: Long): Boolean {
        if (nowMillis < nextTick || (from * 1000).roundToInt() == (to * 1000).roundToInt()) return false
        nextTick = nowMillis + 40
        return true
    }

    fun reset() { nextTick = 0L }
}
