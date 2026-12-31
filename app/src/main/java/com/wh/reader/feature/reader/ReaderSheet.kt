package com.wh.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import kotlinx.coroutines.launch

/** Material handles dismissal and focus. It never settles or flings the user's resize gesture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSheet(
    onDismiss: () -> Unit,
    preview: LayoutPreview? = null,
    initialFraction: Float = .5f,
    content: @Composable (close: (() -> Unit) -> Unit) -> Unit,
) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    val surface = BottomSheetDefaults.ContainerColor
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        sheetGesturesEnabled = false,
        dragHandle = null,
        sheetMaxWidth = Dp.Unspecified,
        shape = RectangleShape,
        containerColor = Color.Transparent,
        contentColor = contentColorFor(surface),
        contentWindowInsets = { WindowInsets(0) },
        scrimColor = if (preview != null) Color.Transparent else BottomSheetDefaults.ScrimColor,
    ) {
        Surface(modifier = Modifier.previewPanel(preview), color = surface) {
            ResizableReaderPanel(initialFraction = initialFraction) {
                content { action ->
                    scope.launch {
                        sheet.hide()
                        if (!sheet.isVisible) action()
                    }
                }
            }
        }
    }
}

/** Only the grip resizes the viewport. Sliders, lists and their scrollbar keep their own gestures. */
@Composable
internal fun ResizableReaderPanel(
    initialFraction: Float = .5f,
    minimumHeight: Dp = 152.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val insets = WindowInsets.safeDrawing
    BoxWithConstraints(
        Modifier.fillMaxWidth().windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        // Preserve the chosen fraction through keyboard and window changes, including rotation.
        val density = LocalDensity.current
        val available = constraints.maxHeight.coerceAtLeast(1).toFloat()
        val minimum = (with(density) { minimumHeight.toPx() } / available).coerceAtMost(1f)
        var fraction by rememberSaveable { mutableFloatStateOf(initialFraction) }
        val drag = rememberDraggableState { delta ->
            fraction = (fraction.coerceAtLeast(minimum) - delta / available).coerceIn(minimum, 1f)
        }
        val height = maxHeight * fraction.coerceAtLeast(minimum)
        // Extend the surface behind the status bar, but keep the handle reachable.
        val safeTop = with(density) { insets.getTop(this).toDp() }
        val top = (safeTop - (maxHeight - height)).coerceAtLeast(0.dp)
        Column(Modifier.fillMaxWidth().height(height).padding(top = top)) {
            val label = stringResource(R.string.reading_panel_height)
            Box(
                Modifier.fillMaxWidth().height(48.dp).testTag("reader-sheet-handle")
                    .draggable(drag, Orientation.Vertical, startDragImmediately = true)
                    .semantics {
                        contentDescription = label
                        progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceAtLeast(minimum), minimum..1f)
                        setProgress { target ->
                            fraction = target.coerceIn(minimum, 1f)
                            true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
            }
            content()
        }
    }
}
