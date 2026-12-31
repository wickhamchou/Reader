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

enum class HanScript(@param:StringRes val label: Int) {
    Original(R.string.reading_script_original),
    Simplified(R.string.reading_script_simplified),
    Traditional(R.string.reading_script_traditional),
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

// Keep the middle 10% of the viewport available even when both margins are at their maximum.
internal val HorizontalMarginPercent = 0..45

data class ReadingStyle(
    val size: Int = 20,
    val font: ReadingFont = ReadingFont.Sans,
    val customFont: CustomFont? = null,
    val weight: Int = 400,
    val lineHeight: Float = 1.65f,
    val letterSpacing: Float = 0f,
    val paragraphSpacing: Int = 8,
    // Horizontal margins are percentages of the reading window. Vertical margins are in dp.
    val leftMargin: Int = 5,
    val rightMargin: Int = 5,
    val topMargin: Int = 16,
    val bottomMargin: Int = 16,
    val doublePage: Boolean = false,
    val showStatusBar: Boolean = false,
    val showNavigationBar: Boolean = false,
    val indent: Int = 2,
    val align: ReadingAlign = ReadingAlign.Start,
    val script: HanScript = HanScript.Original,
    val chineseLayout: Boolean = false,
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
