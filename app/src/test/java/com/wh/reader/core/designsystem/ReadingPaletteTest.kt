package com.wh.reader.core.designsystem

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingPaletteTest {
    @Test
    fun nordMonetKeepsTheInkReadableAsPaperFadesToSurface() {
        // Android 14 on the Nord returned white container text in both modes.
        val light = lightColorScheme(
            primaryContainer = Color(0xFF637D3E),
            onPrimaryContainer = Color.White,
            surface = Color(0xFFF9FAEF),
            primaryFixed = Color(0xFFCEEDA2),
            onPrimaryFixed = Color(0xFF112000),
            onPrimaryFixedVariant = Color(0xFF364E14),
        )
        val dark = light.copy(primaryContainer = Color(0xFF617B3D), surface = Color(0xFF12140E))
        for ((isDark, scheme) in listOf(false to light, true to dark)) {
            val ink = scheme.monetPaper(isDark, 0).foreground
            assertEquals(scheme.surface, scheme.monetPaper(isDark, 100).background)
            for (alpha in 0..100) {
                val page = scheme.monetPaper(isDark, alpha)
                assertEquals(ink, page.foreground)
                val paperLuma = page.background.luminance() + .05f
                val inkLuma = ink.luminance() + .05f
                val contrast = if (isDark) inkLuma / paperLuma else paperLuma / inkLuma
                assertTrue("dark=$isDark transparency=$alpha contrast=$contrast", contrast >= 4.5f)
            }
        }
    }
}
