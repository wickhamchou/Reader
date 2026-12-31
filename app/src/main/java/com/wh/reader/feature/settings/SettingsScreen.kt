package com.wh.reader.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wh.reader.BuildConfig
import com.wh.reader.R
import com.wh.reader.ReaderApplication
import com.wh.reader.core.designsystem.ReadingFont
import com.wh.reader.core.designsystem.ReadingPaper
import com.wh.reader.core.designsystem.colors
import com.wh.reader.core.ui.PageHeader
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.repository.Accent
import com.wh.reader.data.repository.CacheRepository
import com.wh.reader.data.repository.LibraryLicense
import com.wh.reader.data.repository.LicenseRepository
import com.wh.reader.data.repository.ShelfSort
import com.wh.reader.data.repository.ThemeMode
import com.wh.reader.feature.reader.ReadingDefaultsViewModel
import com.wh.reader.feature.reader.ReadingStylePreview

private enum class Panel { Mode, Accent, Text, Layout, Paper, Grid, Sort, License }

private fun modeLabel(mode: ThemeMode) = when (mode) {
    ThemeMode.System -> R.string.theme_system
    ThemeMode.Light -> R.string.reading_light
    ThemeMode.Dark -> R.string.reading_dark
}

private fun accentLabel(accent: Accent) = when (accent) {
    Accent.Jade -> R.string.accent_jade
    Accent.Iris -> R.string.accent_iris
    Accent.Rose -> R.string.accent_rose
    Accent.Ocean -> R.string.accent_ocean
}

private fun layoutLabel(grid: Boolean) = if (grid) R.string.settings_grid else R.string.settings_list

@Composable
private fun ReadingPaper.summary() = stringResource(
    if (useImage && image != null) R.string.reading_image else theme.label,
)

@Composable
internal fun SettingsScreen(defaults: ReadingDefaultsViewModel, onManageBooks: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ReaderApplication
    val model = viewModel {
        SettingsViewModel(app.settings, app.library, CacheRepository(app), LicenseRepository(app.resources))
    }
    val settings by model.settings.collectAsStateWithLifecycle()
    val prefs = settings ?: return
    val style by defaults.style.collectAsStateWithLifecycle()
    val ready by defaults.ready.collectAsStateWithLifecycle()
    val count by model.bookCount.collectAsStateWithLifecycle()
    val cache by model.cacheInfo.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.refreshCache()
        onPauseOrDispose {}
    }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    val dismiss = { panel = null }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        PageHeader(R.string.settings)
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            val mode = when {
                prefs.mode != ThemeMode.System -> modeLabel(prefs.mode)
                isSystemInDarkTheme() -> R.string.theme_system_dark
                else -> R.string.theme_system_light
            }
            SettingsGroup(
                R.string.appearance,
                Setting(R.string.theme_mode, R.drawable.ic_contrast, stringResource(mode)) { panel = Panel.Mode },
                Setting(
                    R.string.theme_black, R.drawable.ic_night, stringResource(R.string.theme_black_summary), prefs.amoled,
                ) { model.update { it.copy(amoled = !it.amoled) } },
                Setting(
                    R.string.dynamic_color, R.drawable.ic_palette,
                    stringResource(R.string.dynamic_color_summary), prefs.dynamicColor,
                ) { model.update { it.copy(dynamicColor = !it.dynamicColor) } },
                if (prefs.dynamicColor) null else Setting(
                    R.string.theme_accent, R.drawable.ic_swatch, stringResource(accentLabel(prefs.accent)),
                ) { panel = Panel.Accent },
            )
            if (ready) {
                val font = style.customFont?.name?.takeIf { style.font == ReadingFont.Custom }
                    ?: stringResource(style.font.label)
                val theme = if (style.followSystem) {
                    stringResource(R.string.settings_paper_pair, style.light.summary(), style.dark.summary())
                } else style.paper(style.manualDark).summary()
                SettingsGroup(
                    R.string.settings_reading,
                    Setting(
                        R.string.settings_font, R.drawable.ic_reader_type,
                        stringResource(R.string.settings_font_summary, font, style.size),
                    ) { panel = Panel.Text },
                    Setting(
                        R.string.settings_typeset, R.drawable.ic_reader_contents,
                        stringResource(R.string.settings_typeset_summary, style.lineHeight, style.paragraphSpacing, style.indent),
                    ) { panel = Panel.Layout },
                    Setting(R.string.settings_paper, R.drawable.ic_palette, theme) { panel = Panel.Paper },
                )
            }
            SettingsGroup(
                R.string.library,
                Setting(
                    R.string.settings_layout, if (prefs.grid) R.drawable.ic_grid_view else R.drawable.ic_view_list,
                    stringResource(layoutLabel(prefs.grid)),
                ) { panel = Panel.Grid },
                Setting(R.string.settings_sort, R.drawable.ic_sort, stringResource(prefs.sort.label)) { panel = Panel.Sort },
                Setting(R.string.settings_covers, R.drawable.ic_auto_stories, checked = prefs.showCovers) {
                    model.update { it.copy(showCovers = !it.showCovers) }
                },
            )
            val cacheLabel = when {
                cache.busy -> stringResource(R.string.settings_calculating)
                cache.failed -> stringResource(R.string.settings_cache_failed)
                cache.released == 0L -> stringResource(R.string.settings_cache_empty)
                cache.released != null -> stringResource(
                    R.string.settings_cache_released, Formatter.formatFileSize(context, checkNotNull(cache.released)),
                )
                else -> Formatter.formatFileSize(context, cache.bytes ?: 0L)
            }
            SettingsGroup(
                R.string.settings_data,
                Setting(
                    R.string.settings_books, R.drawable.ic_folder_open,
                    when (val books = count) {
                        null -> stringResource(R.string.settings_calculating)
                        -1 -> stringResource(R.string.library_load_error)
                        else -> stringResource(R.string.settings_books_count, books)
                    }, action = onManageBooks,
                ),
                Setting(R.string.settings_clear_cache, R.drawable.ic_delete, cacheLabel) {
                    model.refreshCache(clear = true)
                },
            )
            SettingsGroup(
                R.string.about,
                Setting(R.string.app_name, R.drawable.ic_auto_stories_filled, stringResource(R.string.app_intro, BuildConfig.VERSION_NAME)),
                Setting(R.string.licenses, R.drawable.ic_description) { panel = Panel.License },
            )
        }
    }
    when (panel) {
        Panel.Mode -> ChoiceDialog(R.string.theme_mode, ThemeMode.entries, prefs.mode, ::modeLabel, dismiss) { value ->
            model.update { it.copy(mode = value) }
        }
        Panel.Accent -> ChoiceDialog(
            R.string.theme_accent, Accent.entries, prefs.accent, ::accentLabel, dismiss,
            sample = { accent ->
                val colors = accent.colors(dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(colors.primary, colors.secondary, colors.tertiary).forEach {
                        Spacer(Modifier.size(16.dp).background(it, CircleShape))
                    }
                }
            },
        ) { value -> model.update { it.copy(accent = value) } }
        Panel.Text, Panel.Layout, Panel.Paper -> if (ready) {
            val tab = when (panel) { Panel.Layout -> 1; Panel.Paper -> 2; else -> 0 }
            ReadingStylePreview(style, defaults, initialTab = tab, onDismiss = dismiss)
        }
        Panel.Grid -> ChoiceDialog(R.string.settings_layout, listOf(true, false), prefs.grid, ::layoutLabel, dismiss) { value ->
            model.update { it.copy(grid = value) }
        }
        Panel.Sort -> ChoiceDialog(R.string.settings_sort, ShelfSort.entries, prefs.sort, ShelfSort::label, dismiss) { value ->
            model.update { it.copy(sort = value) }
        }
        Panel.License -> {
            val licenses by model.libraryLicenses.collectAsStateWithLifecycle()
            LicenseDialog(licenses, dismiss)
        }
        null -> Unit
    }
}

@Composable
private fun LicenseDialog(licenses: List<LibraryLicense>?, onDismiss: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val detail = licenses?.firstOrNull { it.name == selected }
    val listScroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = { if (detail != null) selected = null else onDismiss() },
        title = { Text(detail?.name ?: stringResource(R.string.licenses)) },
        text = {
            when {
                licenses == null -> CircularProgressIndicator()
                detail == null -> Column(
                    Modifier.verticalScroll(listScroll),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    Text(stringResource(R.string.license_description), Modifier.padding(bottom = 12.dp))
                    licenses.forEachIndexed { index, item ->
                        SegmentedListItem(
                            onClick = hapticClick { selected = item.name },
                            shapes = ListItemDefaults.segmentedShapes(index, licenses.size),
                            supportingContent = { Text(item.license) },
                            trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
                        ) { Text(item.name) }
                    }
                }
                else -> SelectionContainer {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(detail.license, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(detail.credits)
                        Text(detail.text)
                    }
                }
            }
        },
        dismissButton = {
            if (detail != null) {
                TextButton(onClick = hapticClick { selected = null }) { Text(stringResource(R.string.licenses)) }
            }
        },
        confirmButton = {
            TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.close)) }
        },
    )
}
