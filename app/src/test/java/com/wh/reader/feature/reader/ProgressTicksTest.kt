package com.wh.reader.feature.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTicksTest {
    @Test
    fun fastScrubbingHasSeparatePulsesAndNoCatchUpAtRest() {
        val ticks = ProgressTicks()
        // Simulate a high refresh rate drag and a large jump back within the same gesture.
        val pulses = (0 until 100).mapNotNull { frame ->
            val time = frame * 8L
            if (ticks.move(frame / 100f, (frame + 1) / 100f, time)) time else null
        }
        assertTrue(pulses.size in 15..24)
        assertTrue(pulses.zipWithNext().all { (a, b) -> b - a >= 35 })
        assertTrue(ticks.move(1f, .25f, 800))
        assertFalse(ticks.move(.25f, .25f, 1_400))
        assertFalse(ticks.move(.25f, .25001f, 1_500))
        assertTrue(ticks.move(.25f, .26f, 1_510))
        ticks.reset()
        assertTrue(ticks.move(.26f, .1f, 1_520))
    }
}
