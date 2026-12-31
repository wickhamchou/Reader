package com.wh.reader.core.ui

import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.roundToInt

/** Attach feedback to accepted actions, so cancelled presses and scrolling stay silent. */
@Composable
internal fun hapticClick(action: () -> Unit): () -> Unit {
    val feedback = LocalHapticFeedback.current
    return {
        feedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
        action()
    }
}

@Composable
internal fun hapticToggle(action: (Boolean) -> Unit): (Boolean) -> Unit {
    val feedback = LocalHapticFeedback.current
    return { checked ->
        feedback.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        action(checked)
    }
}

/** Compare the snapped positions, including integer percentages drawn without visible ticks. */
@Composable
internal fun SliderState.hapticSteps(onChange: (Int) -> Unit): (Float) -> Unit {
    val feedback = LocalHapticFeedback.current
    return { input ->
        val previous = value.roundToInt()
        value = input
        val next = value.roundToInt()
        if (next != previous) {
            feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onChange(next)
        }
    }
}
