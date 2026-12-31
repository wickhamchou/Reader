package com.wh.reader.core.designsystem

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode

internal val PaperBackground = 0xFFFCFAF3.toInt()
internal val PaperInk = 0xFF262521.toInt()
internal val NightBackground = 0xFF1B1C1E.toInt()
internal val NightInk = 0xFFDADDE2.toInt()

internal data class Paper(val background: Color, val foreground: Color)

// Share each scheme across the page, controls and swatches until the configuration changes.
private class MonetPalettes(context: Context) {
    val light by lazy { dynamicLightColorScheme(context) }
    val dark by lazy { dynamicDarkColorScheme(context) }
}

private val LocalMonetPalettes = staticCompositionLocalOf<MonetPalettes?> { null }

@Composable
private fun rememberMonetPalettes(): MonetPalettes {
    val context = LocalContext.current
    return remember(context, LocalConfiguration.current) { MonetPalettes(context) }
}

@Composable
internal fun monetColors(dark: Boolean): ColorScheme {
    if (LocalInspectionMode.current) return if (dark) InkDark else InkLight
    val palettes = LocalMonetPalettes.current ?: rememberMonetPalettes()
    return if (dark) palettes.dark else palettes.light
}

@Composable
internal fun ReaderPaperTheme(paper: ReadingPaper, content: @Composable (Paper) -> Unit) {
    CompositionLocalProvider(LocalMonetPalettes provides rememberMonetPalettes()) {
        val colors = paper.colors()
        val darkControls = colors.background.luminance() < 0.18f
        MaterialExpressiveTheme(colorScheme = monetColors(darkControls)) { content(colors) }
    }
}

// A ROM can pair even the light primaryContainer with white text. Its ink no longer
// matches once the paper fades into surface. Fixed tones still follow the wallpaper.
internal fun ColorScheme.monetPaper(dark: Boolean, transparency: Int): Paper {
    val tint = if (dark) onPrimaryFixedVariant else primaryFixed
    val ink = if (dark) primaryFixed else onPrimaryFixed
    return Paper(tint.copy(alpha = 1f - transparency / 100f).compositeOver(surface), ink)
}

// Keep page colors separate from UI roles, so any custom ink remains editable.
@Composable
internal fun ReadingPaper.colors(): Paper = when (theme) {
    ReadingTheme.MonetLight, ReadingTheme.MonetDark -> {
        val dark = theme == ReadingTheme.MonetDark
        monetColors(dark).monetPaper(dark, monetTransparency)
    }
    ReadingTheme.Light -> Paper(Color(PaperBackground), Color(PaperInk))
    ReadingTheme.Dark -> Paper(Color(NightBackground), Color(NightInk))
    ReadingTheme.Amoled -> Paper(Color.Black, Color(0xFFE8E8E8))
    ReadingTheme.Green -> Paper(Color(0xFFDFEDDA), Color(0xFF233D2D))
    ReadingTheme.Parchment -> Paper(Color(0xFFF4E5C4), Color(0xFF463522))
    ReadingTheme.Custom -> Paper(Color(background), Color(foreground))
}
