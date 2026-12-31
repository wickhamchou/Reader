package com.wh.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wh.reader.R
import kotlin.math.roundToLong

internal enum class ReaderPanel { Chapters, Search, Style }

@Composable
internal fun BoxScope.ReaderControls(
    title: String,
    count: Long,
    model: ReaderViewModel,
    visible: Boolean,
    onBack: () -> Unit,
    onPanel: (ReaderPanel) -> Unit,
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
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.reader_back))
                }
                Text(
                    title, Modifier.weight(1f).padding(horizontal = 8.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = { onPanel(ReaderPanel.Search) }) {
                    Icon(painterResource(R.drawable.ic_search), stringResource(R.string.reader_lookup_search))
                }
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
                        CompactActions(onPanel)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactActions(onPanel: (ReaderPanel) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalButton(onClick = { onPanel(ReaderPanel.Chapters) }, modifier = Modifier.weight(1f)) {
            Icon(painterResource(R.drawable.ic_reader_contents), null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.reader_lookup_chapters))
        }
        FilledTonalButton(onClick = { onPanel(ReaderPanel.Style) }, modifier = Modifier.weight(1f)) {
            Icon(painterResource(R.drawable.ic_reader_type), null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.reading_layout_tab))
        }
    }
}

@Composable
private fun ProgressSlider(model: ReaderViewModel, count: Long) {
    val position by model.position.collectAsStateWithLifecycle()
    val label = stringResource(R.string.reader_progress)
    val fraction = (position.toDouble() / count).toFloat()
    val slider = rememberSliderState(value = fraction)
    var dragging by remember { mutableStateOf(false) }
    SideEffect { if (!dragging) slider.value = fraction }
    val display = stringResource(R.string.reader_lookup_percent, slider.value * 100.0)
    ReaderOptionGroup(Modifier.padding(horizontal = 16.dp)) {
        ReaderOption {
            SliderLabel(label, display)
            Slider(
                state = slider,
                onValueChange = { dragging = true; slider.value = it },
                onValueChangeFinished = {
                    model.jump((slider.value.toDouble() * count).roundToLong())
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
