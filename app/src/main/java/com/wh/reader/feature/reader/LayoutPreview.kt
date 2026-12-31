package com.wh.reader.feature.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

internal val LocalStylePreview = staticCompositionLocalOf<LayoutPreview> { error("Missing reading style panel") }

internal class LayoutPreview(val idleAlpha: Float = 1f) {
    val rows = mutableStateMapOf<SliderState, Rect>()
}

@Composable
internal fun Modifier.previewSlider(
    slider: SliderState,
    interactions: MutableInteractionSource,
    revealPage: Boolean,
): Modifier {
    val preview = LocalStylePreview.current
    // All settings sliders need protection. In a book only layout adjustments reveal the page.
    if (!revealPage && preview.idleAlpha == 1f) return this
    val pressed by interactions.collectIsPressedAsState()
    if (!pressed && !slider.isDragging) return this
    DisposableEffect(preview, slider) {
        onDispose { preview.rows.remove(slider) }
    }
    return onGloballyPositioned { preview.rows[slider] = it.boundsInRoot() }
}

@Composable
internal fun Modifier.previewPanel(preview: LayoutPreview?): Modifier {
    if (preview == null) return this
    val idleAlpha = preview.idleAlpha
    val rows = preview.rows
    var origin by remember { mutableStateOf(Offset.Zero) }
    // Retain the cutout during the return animation so the released row never flashes dim.
    val cutout = remember { Path() }
    val active = rows.isNotEmpty()
    val focus by animateFloatAsState(
        if (active) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "ReadingPanelFocus",
    )
    return onGloballyPositioned { origin = it.positionInRoot() }
        .graphicsLayer {
            val masking = active || focus > 0f
            compositingStrategy = if (masking) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            alpha = if (masking) 1f else idleAlpha
        }
        .drawWithCache {
            if (rows.isNotEmpty()) {
                cutout.reset()
                for (bounds in rows.values) {
                    if (bounds.isEmpty) continue
                    val row = bounds.translate(-origin)
                    val padded = Rect(
                        row.left - 12.dp.toPx(), row.top - 4.dp.toPx(),
                        row.right + 12.dp.toPx(), row.bottom + 2.dp.toPx(),
                    )
                    cutout.addRoundRect(RoundRect(padded, CornerRadius(14.dp.toPx())))
                }
            }
            onDrawWithContent {
                drawContent()
                if (!active && focus <= 0f) return@onDrawWithContent
                // Fade the composited panel once, without erasing the page underneath it.
                val opacity = idleAlpha + (.3f - idleAlpha) * focus
                clipPath(cutout, ClipOp.Difference) {
                    drawRect(Color.Black, alpha = 1f - opacity, blendMode = BlendMode.DstOut)
                }
                if (!active && idleAlpha < 1f) {
                    drawPath(cutout, Color.Black, alpha = (1f - idleAlpha) * (1f - focus), blendMode = BlendMode.DstOut)
                }
            }
        }
}
