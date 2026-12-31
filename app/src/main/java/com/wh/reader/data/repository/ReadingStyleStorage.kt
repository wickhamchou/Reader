package com.wh.reader.data.repository

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.wh.reader.core.designsystem.CustomFont
import com.wh.reader.core.designsystem.HorizontalMarginPercent
import com.wh.reader.core.designsystem.ReadingFont
import com.wh.reader.core.designsystem.ReadingImage
import com.wh.reader.core.designsystem.ReadingPaper
import com.wh.reader.core.designsystem.ReadingStyle
import com.wh.reader.data.datasource.ReaderAssets
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

internal fun ReaderAssets.FontFile.custom() = CustomFont(name, FontFamily(face), file)
internal fun ReaderAssets.ImageFile.image() = ReadingImage(bitmap.asImageBitmap(), file)

private const val BOOK = "book."
private const val STYLE = "reading_"
private val LegacyMargin = Regex("""(?:book\.\d+\.)?reading_(?:left|right)""")

/** Upgrade defaults and unopened books together, before publishing any styles. */
internal suspend fun DataStore<Preferences>.readWithMigratedMargins(widthDp: Int): Preferences {
    val saved = data.first()
    val legacy = saved.asMap().keys.filter { LegacyMargin.matches(it.name) }
    if (legacy.isEmpty()) return saved
    return edit { values ->
        for (key in legacy) {
            val dp = values[key] as? Int
            values.remove(key)
            val percent = intPreferencesKey("${key.name}_percent")
            if (dp != null && dp in 0..64 && percent !in values) {
                values[percent] = (100f * dp / widthDp).roundToInt().coerceIn(HorizontalMarginPercent)
            }
        }
    }
}

private fun Preferences.Key<*>.styleBookId(): Long? {
    if (!name.startsWith(BOOK) || !name.contains(".$STYLE")) return null
    return name.substring(BOOK.length).substringBefore('.').toLongOrNull()
}

internal fun Preferences.styleBookIds(): Set<Long> =
    asMap().keys.mapNotNullTo(mutableSetOf()) { it.styleBookId() }

internal fun MutablePreferences.removeBookStyles(ids: Set<Long>) {
    val keys = asMap().keys.filter { it.styleBookId() in ids }
    for (key in keys) remove(key)
}

internal fun Preferences.referencedAssets(): MutableSet<String> =
    asMap().mapNotNullTo(mutableSetOf()) { (key, value) ->
        if (key.name.endsWith("_font_file") || key.name.endsWith("_image_file")) value as? String else null
    }

/** Preserve the original global keys. A book gets a complete snapshot only on its first edit. */
internal class ReadingStyleStorage(bookId: Long?) {
    private val prefix = if (bookId == null) STYLE else "$BOOK$bookId.$STYLE"
    private val size = intPreferencesKey("${prefix}size")
    private val fontChoice = stringPreferencesKey("${prefix}font")
    private val fontFile = stringPreferencesKey("${prefix}font_file")
    private val fontName = stringPreferencesKey("${prefix}font_name")
    private val weight = intPreferencesKey("${prefix}weight")
    private val leading = intPreferencesKey("${prefix}line_height_twentieths")
    private val tracking = intPreferencesKey("${prefix}letter_spacing_quarters")
    private val paragraph = intPreferencesKey("${prefix}paragraph")
    private val top = intPreferencesKey("${prefix}top")
    private val bottom = intPreferencesKey("${prefix}bottom")
    private val left = intPreferencesKey("${prefix}left_percent")
    private val right = intPreferencesKey("${prefix}right_percent")
    private val doublePage = booleanPreferencesKey("${prefix}double_page")
    private val showStatusBar = booleanPreferencesKey("${prefix}show_status_bar")
    private val showNavigationBar = booleanPreferencesKey("${prefix}show_navigation_bar")
    private val indent = intPreferencesKey("${prefix}indent")
    private val align = stringPreferencesKey("${prefix}align")
    private val script = stringPreferencesKey("${prefix}script")
    private val chineseLayout = booleanPreferencesKey("${prefix}chinese_layout")
    private val followSystem = booleanPreferencesKey("${prefix}follow_system")
    private val manualDark = booleanPreferencesKey("${prefix}manual_dark")
    private val light = PaperKeys("${prefix}light")
    private val dark = PaperKeys("${prefix}dark")

    fun exists(saved: Preferences) = size in saved

    suspend fun read(
        saved: Preferences,
        assets: ReaderAssets,
        shared: ReadingStyle,
    ): ReadingStyle {
        val values = saved.asMap()
        val defaults = ReadingStyle()
        val custom = values.read(fontFile)?.let { file ->
            shared.customFont?.takeIf { it.file == file } ?:
                loadAsset { assets.font(file, values.read(fontName) ?: "Font").custom() }
        }
        val font = values.choice(fontChoice, defaults.font)
        suspend fun paper(keys: PaperKeys, base: ReadingPaper): ReadingPaper {
            val file = values.read(keys.imageFile)
            val image = file?.let {
                shared.light.image?.takeIf { it.file == file }
                    ?: shared.dark.image?.takeIf { it.file == file }
                    ?: loadAsset { assets.image(file).image() }
            }
            return base.copy(
                theme = values.choice(keys.theme, base.theme),
                background = values.read(keys.background) ?: base.background,
                foreground = values.read(keys.foreground) ?: base.foreground,
                monetTransparency = values.number(keys.monetAlpha, base.monetTransparency, 0..100),
                useImage = values.read(keys.useImage) == true && (file == null || image != null),
                image = image,
                imageTransparency = values.number(keys.imageAlpha, base.imageTransparency, 0..100),
            )
        }
        return defaults.copy(
            size = values.number(size, defaults.size, 12..40),
            font = if (font == ReadingFont.Custom && custom == null) defaults.font else font,
            customFont = custom,
            weight = values.number(weight, defaults.weight, 300..800, 100),
            lineHeight = values.number(leading, (defaults.lineHeight * 20).roundToInt(), 24..48) / 20f,
            letterSpacing = values.number(tracking, 0, 0..16) / 4f,
            paragraphSpacing = values.number(paragraph, defaults.paragraphSpacing, 0..32, 2),
            topMargin = values.number(top, defaults.topMargin, 0..64, 2),
            bottomMargin = values.number(bottom, defaults.bottomMargin, 0..64, 2),
            leftMargin = values.number(left, defaults.leftMargin, HorizontalMarginPercent),
            rightMargin = values.number(right, defaults.rightMargin, HorizontalMarginPercent),
            doublePage = values.read(doublePage) ?: defaults.doublePage,
            showStatusBar = values.read(showStatusBar) ?: defaults.showStatusBar,
            showNavigationBar = values.read(showNavigationBar) ?: defaults.showNavigationBar,
            indent = values.number(indent, defaults.indent, 0..4),
            align = values.choice(align, defaults.align),
            script = values.choice(script, defaults.script),
            chineseLayout = values.read(chineseLayout) ?: defaults.chineseLayout,
            followSystem = values.read(followSystem) ?: defaults.followSystem,
            manualDark = values.read(manualDark) ?: defaults.manualDark,
            light = paper(light, defaults.light),
            dark = paper(dark, defaults.dark),
        )
    }

    fun missingAssets(saved: Preferences, style: ReadingStyle) =
        (fontFile in saved && style.customFont == null) ||
            (light.imageFile in saved && style.light.image == null) ||
            (dark.imageFile in saved && style.dark.image == null)

    fun write(values: MutablePreferences, style: ReadingStyle) {
        values[size] = style.size
        values[fontChoice] = style.font.name
        val custom = style.customFont
        if (custom == null) {
            values.remove(fontFile)
            values.remove(fontName)
        } else {
            values[fontFile] = custom.file
            values[fontName] = custom.name
        }
        values[weight] = style.weight
        values[leading] = (style.lineHeight * 20).roundToInt()
        values[tracking] = (style.letterSpacing * 4).roundToInt()
        values[paragraph] = style.paragraphSpacing
        values[top] = style.topMargin
        values[bottom] = style.bottomMargin
        values[left] = style.leftMargin
        values[right] = style.rightMargin
        values[doublePage] = style.doublePage
        values[showStatusBar] = style.showStatusBar
        values[showNavigationBar] = style.showNavigationBar
        values[indent] = style.indent
        values[align] = style.align.name
        values[script] = style.script.name
        values[chineseLayout] = style.chineseLayout
        values[followSystem] = style.followSystem
        values[manualDark] = style.manualDark
        light.write(values, style.light)
        dark.write(values, style.dark)
    }
}

private class PaperKeys(prefix: String) {
    val theme = stringPreferencesKey("${prefix}_theme")
    val background = intPreferencesKey("${prefix}_background")
    val foreground = intPreferencesKey("${prefix}_foreground")
    val monetAlpha = intPreferencesKey("${prefix}_monet_alpha")
    val useImage = booleanPreferencesKey("${prefix}_use_image")
    val imageFile = stringPreferencesKey("${prefix}_image_file")
    val imageAlpha = intPreferencesKey("${prefix}_image_alpha")

    fun write(values: MutablePreferences, paper: ReadingPaper) {
        values[theme] = paper.theme.name
        values[background] = paper.background
        values[foreground] = paper.foreground
        values[monetAlpha] = paper.monetTransparency
        values[useImage] = paper.useImage
        values[imageAlpha] = paper.imageTransparency
        if (paper.image == null) values.remove(imageFile) else values[imageFile] = paper.image.file
    }
}

private typealias StoredValues = Map<Preferences.Key<*>, Any>

private inline fun <reified T> StoredValues.read(key: Preferences.Key<T>): T? = get(key) as? T

private fun StoredValues.number(key: Preferences.Key<Int>, default: Int, range: IntRange, step: Int = 1): Int =
    read(key)?.takeIf { it in range && (it - range.first) % step == 0 } ?: default

private inline fun <reified T : Enum<T>> StoredValues.choice(key: Preferences.Key<String>, default: T): T {
    val name = read(key)
    return enumValues<T>().firstOrNull { it.name == name } ?: default
}

private suspend fun <T> loadAsset(load: suspend () -> T): T? = try {
    load()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
