package com.wh.reader.core.designsystem

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import com.wh.reader.R

enum class ReadingFont(val family: FontFamily, @param:StringRes val label: Int) {
    Sans(FontFamily.SansSerif, R.string.reading_sans),
    Serif(FontFamily.Serif, R.string.reading_serif),
    Mono(FontFamily.Monospace, R.string.reading_mono),
    Custom(FontFamily.Default, R.string.reading_custom),
}

enum class ReadingAlign(val alignment: TextAlign, @param:StringRes val label: Int) {
    Start(TextAlign.Start, R.string.reading_start),
    Justify(TextAlign.Justify, R.string.reading_justify),
    Center(TextAlign.Center, R.string.reading_center),
    End(TextAlign.End, R.string.reading_end),
}

enum class ReadingTheme(@param:StringRes val label: Int) {
    MonetLight(R.string.reading_monet_light),
    MonetDark(R.string.reading_monet_dark),
    Light(R.string.reading_light),
    Dark(R.string.reading_dark),
    Amoled(R.string.reading_amoled),
    Green(R.string.reading_green),
    Parchment(R.string.reading_parchment),
    Custom(R.string.reading_custom),
}

data class ReadingPaper(
    val theme: ReadingTheme = ReadingTheme.MonetLight,
    val background: Int = PaperBackground,
    val foreground: Int = PaperInk,
    val monetTransparency: Int = 84,
    val useImage: Boolean = false,
    val image: ReadingImage? = null,
    val imageTransparency: Int = 70,
)

data class ReadingImage(val bitmap: ImageBitmap, val file: String)

data class CustomFont(val name: String, val family: FontFamily, val file: String)

data class ReadingStyle(
    val size: Int = 20,
    val font: ReadingFont = ReadingFont.Sans,
    val customFont: CustomFont? = null,
    val weight: Int = 400,
    val lineHeight: Float = 1.65f,
    val letterSpacing: Float = 0f,
    val paragraphSpacing: Int = 8,
    val leftMargin: Int = 20,
    val rightMargin: Int = 20,
    val topMargin: Int = 16,
    val bottomMargin: Int = 16,
    val showStatusBar: Boolean = false,
    val showNavigationBar: Boolean = false,
    val indent: Int = 2,
    val align: ReadingAlign = ReadingAlign.Start,
    val followSystem: Boolean = false,
    val manualDark: Boolean = false,
    val light: ReadingPaper = ReadingPaper(),
    val dark: ReadingPaper = ReadingPaper(
        theme = ReadingTheme.MonetDark,
        background = NightBackground,
        foreground = NightInk,
    ),
) {
    fun darkSlot(systemDark: Boolean) = if (followSystem) systemDark else manualDark
    fun paper(darkSlot: Boolean) = if (darkSlot) dark else light
    fun withPaper(darkSlot: Boolean, paper: ReadingPaper) =
        if (darkSlot) copy(dark = paper) else copy(light = paper)
}
