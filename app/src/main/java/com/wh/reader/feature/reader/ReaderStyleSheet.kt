package com.wh.reader.feature.reader

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.annotation.StringRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wh.reader.R
import com.wh.reader.core.designsystem.HanScript
import com.wh.reader.core.designsystem.HorizontalMarginPercent
import com.wh.reader.core.designsystem.ReadingAlign
import com.wh.reader.core.designsystem.ReadingFont
import com.wh.reader.core.designsystem.ReadingStyle
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.core.ui.hapticSteps
import com.wh.reader.core.ui.hapticToggle
import com.wh.reader.data.repository.ReadingProblem
import kotlin.math.roundToInt

@Composable
internal fun ReaderStyleSheet(
    style: ReadingStyle,
    defaults: ReadingDefaultsViewModel,
    fixedLayout: Boolean = false,
    onDismiss: () -> Unit,
    onCloseButton: () -> Unit,
) {
    val preview = remember { LayoutPreview() }
    ReaderSheet(onDismiss, preview = preview) { close ->
        ReaderStyleContent(style, defaults, preview, fixedLayout = fixedLayout) { close(onCloseButton) }
    }
}

@Composable
internal fun ReaderStyleContent(
    style: ReadingStyle,
    defaults: ReadingDefaultsViewModel,
    preview: LayoutPreview,
    onChapters: (() -> Unit)? = null,
    initialTab: Int = 0,
    fixedLayout: Boolean = false,
    onDismiss: () -> Unit,
) {
    val title = stringResource(R.string.reading_style_panel)
    val tabs = listOfNotNull(
        R.string.reading_text_tab.takeUnless { fixedLayout },
        R.string.reading_layout_tab,
        R.string.reading_theme_tab,
    )
    var tab by rememberSaveable(fixedLayout) { mutableIntStateOf(if (fixedLayout) 0 else initialTab) }
    val loading by defaults.loading.collectAsStateWithLifecycle()
    val failed by defaults.failed.collectAsStateWithLifecycle()
    val ready by defaults.ready.collectAsStateWithLifecycle()
    val problem by defaults.problem.collectAsStateWithLifecycle()
    DisposableEffect(defaults) {
        onDispose { defaults.flush() }
    }
    var target by rememberSaveable { mutableStateOf<AssetTarget?>(null) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val pending = target
        target = null
        if (pending != null && uri != null) defaults.select(pending, uri)
    }
    fun pick(asset: AssetTarget) {
        if (loading || target != null) return
        target = asset
        // Some providers report local TTF/TTC files as application/octet-stream.
        try {
            picker.launch(arrayOf(if (asset == AssetTarget.Font) "*/*" else "image/*"))
        } catch (_: ActivityNotFoundException) {
            target = null
            defaults.failed.value = asset
        } catch (_: SecurityException) {
            target = null
            defaults.failed.value = asset
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        val wide = maxWidth >= 700.dp && LocalDensity.current.fontScale <= 1.4f
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onChapters != null) {
                    IconButton(onClick = hapticClick(onChapters)) {
                        Icon(painterResource(R.drawable.ic_reader_contents), stringResource(R.string.reader_lookup_chapters))
                    }
                }
                PrimaryTabRow(
                    selectedTabIndex = tab,
                    modifier = Modifier.weight(1f),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    tabs.forEachIndexed { index, label ->
                        Tab(
                            selected = index == tab,
                            onClick = hapticClick { tab = index },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                stringResource(label),
                                Modifier.padding(vertical = 6.dp),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }
                IconButton(onClick = hapticClick(onDismiss)) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                }
            }
            if (loading || !ready || problem == ReadingProblem.Load) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!ready) return@Column
            val errorMessage = when {
                failed == AssetTarget.Font -> R.string.reading_font_failed
                failed != null -> R.string.reading_image_failed
                problem == ReadingProblem.Load -> R.string.reading_load_failed
                problem == ReadingProblem.Save -> R.string.reading_save_failed
                problem == ReadingProblem.MissingAsset -> R.string.reading_asset_missing
                else -> null
            }
            if (errorMessage != null) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(errorMessage),
                        Modifier.weight(1f), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (problem != ReadingProblem.Load) IconButton(onClick = hapticClick {
                        if (failed != null) defaults.failed.value = null else defaults.problem.value = null
                    }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                    }
                }
            }
            if (problem == ReadingProblem.Load) return@Column
            val scroll = listOf(rememberScrollState(), rememberScrollState(), rememberScrollState())[tab]
            key(tab) {
                Column(
                    modifier = Modifier.fillMaxSize().readerScrollbar(scroll).verticalScroll(scroll)
                        .padding(horizontal = if (wide) 24.dp else 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (defaults.bookId != null) {
                        val customized by defaults.customized.collectAsStateWithLifecycle()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(
                                    if (customized) R.string.reading_book_style else R.string.reading_inherit_style,
                                ),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (customized) {
                                TextButton(onClick = hapticClick(defaults::reset), enabled = !loading) {
                                    Text(stringResource(R.string.reading_reset_style))
                                }
                            }
                        }
                    }
                    CompositionLocalProvider(LocalStylePreview provides preview) {
                        when (tabs[tab]) {
                            R.string.reading_text_tab -> TextOptions(style, wide, defaults::change) { pick(AssetTarget.Font) }
                            R.string.reading_layout_tab -> LayoutOptions(style, wide, fixedLayout, defaults::change)
                            else -> ThemeOptions(style, wide, defaults::change, ::pick)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionColumns(wide: Boolean, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (wide) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReaderOptionGroup(Modifier.weight(1f), first)
            ReaderOptionGroup(Modifier.weight(1f), second)
        }
    } else {
        ReaderOptionGroup {
            first()
            second()
        }
    }
}

@Composable
private fun TextOptions(style: ReadingStyle, wide: Boolean, change: (ReadingStyle) -> Unit, pickFont: () -> Unit) {
    OptionColumns(wide, first = {
        ReaderOption {
            Adjustment(R.string.reading_size, stringResource(R.string.reading_size_value, style.size), style.size, 12..40) {
                change(style.copy(size = it))
            }
        }
        ReaderOption(title = R.string.reading_font) {
            ChoiceGroup(ReadingFont.entries, style.font, {
                if (it == ReadingFont.Custom && style.customFont == null) pickFont() else change(style.copy(font = it))
            }) { Text(stringResource(it.label), fontFamily = it.family) }
            if (style.font == ReadingFont.Custom && style.customFont != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(style.customFont.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = hapticClick(pickFont)) { Text(stringResource(R.string.reading_replace_font)) }
                }
            }
        }
    }, second = {
        ReaderOption {
            Adjustment(R.string.reading_weight, style.weight.toString(), style.weight, 300..800, step = 100) {
                change(style.copy(weight = it))
            }
        }
        ReaderOption {
            Adjustment(
                R.string.reading_tracking,
                stringResource(R.string.reading_spacing_value, style.letterSpacing),
                (style.letterSpacing * 4).roundToInt(), 0..16,
            ) { change(style.copy(letterSpacing = it / 4f)) }
        }
    })
}

@Composable
private fun LayoutOptions(
    style: ReadingStyle,
    wide: Boolean,
    fixedLayout: Boolean,
    change: (ReadingStyle) -> Unit,
) {
    OptionColumns(wide, first = {
        if (fixedLayout) {
            ReaderSwitch(R.string.reading_double_page, style.doublePage, R.string.reading_double_page_hint) {
                change(style.copy(doublePage = it))
            }
            if (wide) SystemBarOptions(style, change)
            return@OptionColumns
        }
        ReaderOption {
            Adjustment(
                R.string.reading_leading,
                stringResource(R.string.reading_line_height_value, style.lineHeight),
                (style.lineHeight * 20).roundToInt(), 24..48,
                revealPage = true,
            ) { change(style.copy(lineHeight = it / 20f)) }
        }
        ReaderOption {
            Distance(R.string.reading_paragraph, style.paragraphSpacing, 32) {
                change(style.copy(paragraphSpacing = it))
            }
        }
        ReaderOption {
            Adjustment(R.string.reading_indent, stringResource(R.string.reading_indent_value, style.indent), style.indent, 0..4) {
                change(style.copy(indent = it))
            }
        }
        ReaderOption(title = R.string.reading_align) {
            ChoiceGroup(ReadingAlign.entries, style.align, { change(style.copy(align = it)) }) {
                Text(stringResource(it.label))
            }
        }
        ReaderSwitch(R.string.reading_chinese_layout, style.chineseLayout, R.string.reading_chinese_layout_hint) {
            val align = when {
                it -> ReadingAlign.Justify
                style.align == ReadingAlign.Justify -> ReadingAlign.Start
                else -> style.align
            }
            change(style.copy(chineseLayout = it, align = align))
        }
        ReaderOption(title = R.string.reading_script) {
            ChoiceGroup(HanScript.entries, style.script, { change(style.copy(script = it)) }) {
                Text(stringResource(it.label))
            }
        }
    }, second = {
        ReaderOption {
            Text(
                stringResource(R.string.reading_margins),
                Modifier.padding(bottom = 6.dp).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Column(verticalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 4.dp)) {
                Distance(R.string.reading_top, style.topMargin) { change(style.copy(topMargin = it)) }
                Distance(R.string.reading_bottom, style.bottomMargin) { change(style.copy(bottomMargin = it)) }
                HorizontalMargin(R.string.reading_left, style.leftMargin) { change(style.copy(leftMargin = it)) }
                HorizontalMargin(R.string.reading_right, style.rightMargin) { change(style.copy(rightMargin = it)) }
            }
        }
        if (!fixedLayout || !wide) SystemBarOptions(style, change)
    })
}

@Composable
private fun SystemBarOptions(style: ReadingStyle, change: (ReadingStyle) -> Unit) {
    ReaderSwitch(R.string.reading_show_status_bar, style.showStatusBar) {
        change(style.copy(showStatusBar = it))
    }
    ReaderSwitch(R.string.reading_show_navigation_bar, style.showNavigationBar) {
        change(style.copy(showNavigationBar = it))
    }
}

@Composable
private fun HorizontalMargin(@StringRes label: Int, value: Int, change: (Int) -> Unit) {
    Adjustment(
        label, stringResource(R.string.reading_margin_percent, value), value, HorizontalMarginPercent,
        revealPage = true, onChange = change,
    )
}

@Composable
private fun Distance(@StringRes label: Int, value: Int, max: Int = 64, change: (Int) -> Unit) {
    Adjustment(
        label, stringResource(R.string.reading_distance_value, value), value, 0..max,
        step = 2, revealPage = true, onChange = change,
    )
}

@Composable
internal fun <T> ChoiceGroup(
    choices: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> Unit,
) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { choice ->
            ToggleButton(
                checked = choice == selected,
                onCheckedChange = hapticToggle { if (it) onSelect(choice) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) { label(choice) }
        }
    }
}

@Composable
internal fun Adjustment(
    @StringRes title: Int,
    display: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    revealPage: Boolean = false,
    onChange: (Int) -> Unit,
) {
    val label = stringResource(title)
    val slider = rememberSliderState(
        value = value.toFloat(),
        trackRange = range.first.toFloat()..range.last.toFloat(),
        // Keep percentage tracks smooth instead of squeezing 99 ticks behind the thumb.
        steps = if (range == 0..100 && step == 1) 0 else (range.last - range.first) / step - 1,
    )
    val interactions = remember { MutableInteractionSource() }
    SideEffect { slider.value = value.toFloat() }
    Column(Modifier.previewSlider(slider, interactions, revealPage)) {
        SliderLabel(label, display)
        Slider(
            state = slider,
            interactionSource = interactions,
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = display
            },
            onValueChange = slider.hapticSteps(onChange),
        )
    }
}
