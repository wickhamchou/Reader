package com.wh.reader.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.wh.reader.data.repository.Accent

internal fun Accent.colors(dark: Boolean): ColorScheme = when (this) {
    Accent.Jade -> if (dark) InkDark else InkLight
    Accent.Iris -> if (dark) IrisDark else IrisLight
    Accent.Rose -> if (dark) RoseDark else RoseLight
    Accent.Ocean -> if (dark) OceanDark else OceanLight
}

// Material's baseline palette uses violet as its primary hue.
private val IrisLight = lightColorScheme()
private val IrisDark = darkColorScheme()

internal val InkLight = lightColorScheme(
    primary = Color(0xFF006B5B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9AF2DB),
    onPrimaryContainer = Color(0xFF005144),
    inversePrimary = Color(0xFF7DD5BF),
    secondary = Color(0xFF4B635C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCEE9DF),
    onSecondaryContainer = Color(0xFF344C45),
    tertiary = Color(0xFF65558F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE9DDFF),
    onTertiaryContainer = Color(0xFF4D3D75),
    background = Color(0xFFF5FBF7),
    onBackground = Color(0xFF171D1B),
    surface = Color(0xFFF5FBF7),
    onSurface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFFDBE5DF),
    onSurfaceVariant = Color(0xFF3F4945),
    surfaceTint = Color(0xFF006B5B),
    inverseSurface = Color(0xFF2B3230),
    inverseOnSurface = Color(0xFFECF2EE),
    outline = Color(0xFF6F7975),
    outlineVariant = Color(0xFFBFC9C4),
    surfaceDim = Color(0xFFD5DBD8),
    surfaceBright = Color(0xFFF5FBF7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF5F1),
    surfaceContainer = Color(0xFFE9EFEB),
    surfaceContainerHigh = Color(0xFFE3EAE6),
    surfaceContainerHighest = Color(0xFFDDE4E0),
)

internal val InkDark = InkLight.darkPalette(
    onPrimary = Color(0xFF00382E),
    secondary = Color(0xFFB2CCC3),
    onSecondary = Color(0xFF1E352F),
    tertiary = Color(0xFFCFBDFE),
    onTertiary = Color(0xFF36275D),
    outline = Color(0xFF89938E),
    surface = Color(0xFF0F1513),
    bright = Color(0xFF353B39),
    lowest = Color(0xFF0A100E),
    container = Color(0xFF1B211F),
    high = Color(0xFF252B29),
    highest = Color(0xFF303634),
)

private val RoseLight = lightColorScheme(
    primary = Color(0xFF904A60),
    primaryContainer = Color(0xFFFFD9E2),
    onPrimaryContainer = Color(0xFF733349),
    inversePrimary = Color(0xFFFFB1C7),
    secondary = Color(0xFF74565F),
    secondaryContainer = Color(0xFFFFD9E2),
    onSecondaryContainer = Color(0xFF5A3F47),
    tertiary = Color(0xFF7C5635),
    tertiaryContainer = Color(0xFFFFDCC1),
    onTertiaryContainer = Color(0xFF613F20),
    background = Color(0xFFFFF8F8),
    onBackground = Color(0xFF22191C),
    surface = Color(0xFFFFF8F8),
    onSurface = Color(0xFF22191C),
    surfaceVariant = Color(0xFFF2DDE2),
    onSurfaceVariant = Color(0xFF514347),
    inverseSurface = Color(0xFF382E31),
    inverseOnSurface = Color(0xFFFDEDF0),
    outline = Color(0xFF837377),
    outlineVariant = Color(0xFFD5C2C6),
    surfaceDim = Color(0xFFE7D6D9),
    surfaceBright = Color(0xFFFFF8F8),
    surfaceContainerLow = Color(0xFFFFF0F3),
    surfaceContainer = Color(0xFFFBEAEC),
    surfaceContainerHigh = Color(0xFFF5E4E7),
    surfaceContainerHighest = Color(0xFFEFDDE1),
)

private val RoseDark = RoseLight.darkPalette(
    onPrimary = Color(0xFF561D32),
    secondary = Color(0xFFE3BDC7),
    onSecondary = Color(0xFF422931),
    tertiary = Color(0xFFEFBF98),
    onTertiary = Color(0xFF472A0C),
    outline = Color(0xFF9E8C90),
    surface = Color(0xFF191114),
    bright = Color(0xFF403739),
    lowest = Color(0xFF140C0E),
    container = Color(0xFF261D20),
    high = Color(0xFF31282B),
    highest = Color(0xFF3C3235),
)

private val OceanLight = lightColorScheme(
    primary = Color(0xFF16658A),
    primaryContainer = Color(0xFFC7E7FF),
    onPrimaryContainer = Color(0xFF004C6B),
    inversePrimary = Color(0xFF8CCFF6),
    secondary = Color(0xFF4E616D),
    secondaryContainer = Color(0xFFD1E5F4),
    onSecondaryContainer = Color(0xFF364955),
    tertiary = Color(0xFF615A7C),
    tertiaryContainer = Color(0xFFE7DEFF),
    onTertiaryContainer = Color(0xFF494364),
    background = Color(0xFFF6FAFE),
    onBackground = Color(0xFF181C20),
    surface = Color(0xFFF6FAFE),
    onSurface = Color(0xFF181C20),
    surfaceVariant = Color(0xFFDDE3E9),
    onSurfaceVariant = Color(0xFF41484D),
    inverseSurface = Color(0xFF2D3135),
    inverseOnSurface = Color(0xFFEEF1F6),
    outline = Color(0xFF71787E),
    outlineVariant = Color(0xFFC1C7CE),
    surfaceDim = Color(0xFFD7DADE),
    surfaceBright = Color(0xFFF6FAFE),
    surfaceContainerLow = Color(0xFFF0F4F8),
    surfaceContainer = Color(0xFFEBEEF3),
    surfaceContainerHigh = Color(0xFFE5E8ED),
    surfaceContainerHighest = Color(0xFFDFE3E7),
)

private val OceanDark = OceanLight.darkPalette(
    onPrimary = Color(0xFF00354B),
    secondary = Color(0xFFB5C9D8),
    onSecondary = Color(0xFF20333E),
    tertiary = Color(0xFFCAC1EA),
    onTertiary = Color(0xFF332D4B),
    outline = Color(0xFF8B9298),
    surface = Color(0xFF101418),
    bright = Color(0xFF363A3E),
    lowest = Color(0xFF0B0F12),
    container = Color(0xFF1C2024),
    high = Color(0xFF262A2E),
    highest = Color(0xFF313539),
)

// Paired light and dark roles share the same tonal steps in these palettes.
private fun ColorScheme.darkPalette(
    onPrimary: Color,
    secondary: Color,
    onSecondary: Color,
    tertiary: Color,
    onTertiary: Color,
    outline: Color,
    surface: Color,
    bright: Color,
    lowest: Color,
    container: Color,
    high: Color,
    highest: Color,
) = darkColorScheme(
    primary = inversePrimary,
    onPrimary = onPrimary,
    primaryContainer = onPrimaryContainer,
    onPrimaryContainer = primaryContainer,
    inversePrimary = primary,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = onSecondaryContainer,
    onSecondaryContainer = secondaryContainer,
    tertiary = tertiary,
    onTertiary = onTertiary,
    tertiaryContainer = onTertiaryContainer,
    onTertiaryContainer = tertiaryContainer,
    background = surface,
    onBackground = surfaceContainerHighest,
    surface = surface,
    onSurface = surfaceContainerHighest,
    surfaceVariant = onSurfaceVariant,
    onSurfaceVariant = outlineVariant,
    inverseSurface = surfaceContainerHighest,
    inverseOnSurface = inverseSurface,
    outline = outline,
    outlineVariant = onSurfaceVariant,
    surfaceDim = surface,
    surfaceBright = bright,
    surfaceContainerLowest = lowest,
    surfaceContainerLow = onSurface,
    surfaceContainer = container,
    surfaceContainerHigh = high,
    surfaceContainerHighest = highest,
)
