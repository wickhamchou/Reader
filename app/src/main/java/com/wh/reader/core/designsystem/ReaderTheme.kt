package com.wh.reader.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.wh.reader.data.repository.AppSettings
import com.wh.reader.data.repository.ThemeMode

@Composable
fun ReaderTheme(
    settings: AppSettings,
    content: @Composable () -> Unit,
) {
    val dark = when (settings.mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val palette = if (settings.dynamicColor) monetColors(dark) else settings.accent.colors(dark)
    val amoled = dark && settings.amoled
    val colors = remember(palette, amoled) {
        if (amoled) {
            palette.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceDim = Color.Black,
                surfaceContainerLowest = Color.Black,
            )
        } else {
            palette
        }
    }
    MaterialExpressiveTheme(colorScheme = colors, content = content)
}
