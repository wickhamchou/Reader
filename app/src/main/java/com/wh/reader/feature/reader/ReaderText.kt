package com.wh.reader.feature.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.wh.reader.R
import com.wh.reader.core.designsystem.HanScript
import com.wh.reader.core.designsystem.HorizontalMarginPercent
import com.wh.reader.core.designsystem.ReadingFont
import com.wh.reader.core.designsystem.ReadingStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

private val HeadingPadding = 12.dp
private val Passage.hasTopSpacing get() = heading && start != 0L
private val Traditional = LocaleList("zh-Hant")
private val Simplified = LocaleList("zh-Hans")
private val Chinese = LocaleList("zh")
private object ReplaceNameKey

internal fun ReadingStyle.bodyStyle() = TextStyle(
    fontFamily = if (font == ReadingFont.Custom) customFont?.family else font.family,
    fontSize = size.sp,
    fontWeight = FontWeight(weight),
    lineHeight = (size * lineHeight).sp,
    letterSpacing = letterSpacing.sp,
    textAlign = align.alignment,
    localeList = when (script) {
        HanScript.Simplified -> Simplified
        HanScript.Traditional -> Traditional
        HanScript.Original -> if (chineseLayout) Chinese else null
    },
    lineBreak = if (chineseLayout) LineBreak.Simple.copy(strictness = LineBreak.Strictness.Strict) else LineBreak.Simple,
    // Allow CJK fonts to tighten adjacent full-width punctuation without changing the text.
    fontFeatureSettings = if (chineseLayout) "chws" else null,
)

internal fun TextStyle.indented(style: ReadingStyle) = copy(textIndent = TextIndent(firstLine = style.indent.em))

@Composable
internal fun Modifier.readingMargins(style: ReadingStyle): Modifier {
    // System bars overlay the page. Only the reader margins reserve vertical space.
    val bars = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    return padding(top = style.topMargin.dp, bottom = style.bottomMargin.dp).layout { measurable, constraints ->
        // Count cutouts towards the requested margin instead of shifting the centre of the page.
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        fun pixels(percent: Int) = width * percent.coerceIn(HorizontalMarginPercent) / 100
        val left = maxOf(pixels(style.leftMargin), bars.getLeft(this, layoutDirection))
        val right = maxOf(pixels(style.rightMargin), bars.getRight(this, layoutDirection))
        val page = measurable.measure(constraints.offset(horizontal = -left - right))
        layout(page.width + left + right, page.height) { page.place(left, 0) }
    }
}

@Composable
internal fun ReaderText(
    page: ReaderPage,
    style: ReadingStyle,
    ink: Color,
    model: ReaderViewModel,
    onTap: (hadSelection: Boolean) -> Unit,
    onReplaceName: (String) -> Unit,
    autoScroll: AutoScrollState,
    transform: ReadingTextTransform,
    modifier: Modifier = Modifier,
) {
    val selection = key(page.revision, style, transform) { rememberSelectionState() }
    val tap by rememberUpdatedState(onTap)
    fun handleTap(hadSelection: Boolean) {
        if (hadSelection) selection.clear()
        tap(hadSelection)
    }
    val label = stringResource(
        when {
            autoScroll.running -> R.string.reader_auto_pause
            autoScroll.paused -> R.string.reader_auto_resume
            else -> R.string.reader_toggle
        },
    )
    BoxWithConstraints(
        modifier = modifier
            .semantics { onClick(label) { handleTap(selection.selectedTexts.isNotEmpty()); true } }
            .pointerInput(autoScroll, selection) {
                // Observe taps without taking the pointer away from selection or scrolling.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    // The scroll gesture handler owns this entire contact, even if it
                    // pauses on a second finger or exits before the final up.
                    if (autoScroll.active) return@awaitEachGesture
                    // SelectionContainer can clear its selection before the tap reaches us.
                    val hadSelection = selection.selectedTexts.isNotEmpty()
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    if (up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
                        (up.position - down.position).getDistance() < viewConfiguration.touchSlop
                    ) handleTap(hadSelection)
                }
            }
            .readingMargins(style),
    ) {
        val pages = page.book.document.pages
        if (pages?.fixedLayout == true) {
            // A contents jump reveals the entire selected spread, even if the previous
            // viewport was zoomed into the opposite column.
            key(constraints, LocalDensity.current, style.doublePage, page.viewRevision) {
                FixedPageList(page, pages, style.doublePage, model, autoScroll)
            }
            return@BoxWithConstraints
        }
        val textStyle = style.bodyStyle()
        key(page.revision, constraints, LocalDensity.current, textStyle, style.indent, style.paragraphSpacing, transform) {
            PassageList(page, model, textStyle, style, ink, constraints.maxWidth, autoScroll, transform, selection, onReplaceName)
        }
    }
}

@Composable
private fun PassageList(
    page: ReaderPage, model: ReaderViewModel, textStyle: TextStyle, style: ReadingStyle, ink: Color,
    width: Int, autoScroll: AutoScrollState, transform: ReadingTextTransform,
    selection: SelectionState, onReplaceName: (String) -> Unit,
) {
    val content = checkNotNull(page.window)
    val window by rememberUpdatedState(content)
    val target = remember { model.position.value }
    val initialIndex = remember { window.indexAt(target.toLong()) }
    val state = remember { LazyListState(initialIndex) }
    AutoScrollEffect(state, content.passages.last().start, content.lastBlock, autoScroll)
    val layouts = remember { mutableStateMapOf<Long, MeasuredPassage>() }
    val images = page.book.document.pages
    val headingPaddingPx = with(LocalDensity.current) { HeadingPadding.roundToPx() }
    // LazyColumn looks up stable keys in a small range around the old index. Evicting a
    // whole block can move that index by hundreds of short paragraphs, outside that range.
    // Rebase before the list remeasures, retaining both the paragraph and its pixel offset.
    val applied = remember { WindowAnchor(content.passages.first().start) }
    SideEffect {
        val next = content
        if (applied.first != next.passages.first().start) {
            val visible = state.layoutInfo.visibleItemsInfo.firstOrNull()
            if (visible != null) {
                val index = next.indexAt(visible.key as Long)
                state.requestScrollToItem(index, -visible.offset)
            }
        }
        applied.first = next.passages.first().start
    }
    val indented = textStyle.indented(style)
    val heading = textStyle.copy(
        fontSize = (style.size * 1.18f).sp,
        lineHeight = (style.size * 1.65f).sp,
        fontWeight = FontWeight(maxOf(600, style.weight)),
    )
    val colors = MaterialTheme.colorScheme
    val highlight = SpanStyle(background = colors.tertiaryContainer, color = colors.onTertiaryContainer)

    val replaceLabel = stringResource(R.string.reader_name_replace)
    val feedback = LocalHapticFeedback.current
    SelectionContainer(
        state = selection,
        modifier = Modifier.filterTextContextMenuComponents {
            it.key == TextContextMenuKeys.CopyKey || it.key === ReplaceNameKey
        }.appendTextContextMenuComponents {
            item(key = ReplaceNameKey, label = replaceLabel, leadingIcon = R.drawable.ic_name_replace) {
                val name = selection.selectedTexts.joinToString("") { it.text }
                close()
                selection.clear()
                if (name.isNotBlank()) {
                    feedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    onReplaceName(name)
                }
            }
        },
    ) {
        LazyColumn(Modifier.fillMaxSize().testTag("reader-text"), state = state) {
            items(content.passages, key = { it.start }) { row ->
                val image = images?.get(row.start)
                if (image != null) {
                    BookImageRow(image, Modifier.fillMaxWidth())
                    return@items
                }
                DisposableEffect(row.start) { onDispose { layouts.remove(row.start) } }
                val shown = remember(row, transform) { transform.apply(row.text) }
                val annotated = remember(row, shown, page.match, highlight) {
                    buildAnnotatedString {
                        append(shown.text)
                        page.match?.let {
                            val from = maxOf(it.start, row.start)
                            val end = minOf(it.start + it.length, row.start + row.text.length)
                            if (from < end) addStyle(
                                highlight, shown.displayOffset((from - row.start).toInt()),
                                shown.displayOffset((end - row.start).toInt(), end = true),
                            )
                        }
                    }
                }
                // Spacing separates passages, never the first or last line from the screen edge.
                val last = content.lastBlock && row.start == content.passages.last().start
                val after = if (row.paragraphEnd) style.paragraphSpacing.dp else 0.dp
                ReaderParagraph(
                    annotated,
                    width = width,
                    modifier = Modifier.fillMaxWidth().padding(
                        top = if (row.hasTopSpacing) HeadingPadding else 0.dp,
                        bottom = when {
                            last -> 0.dp
                            row.heading -> HeadingPadding + after
                            else -> after
                        },
                    ),
                    color = ink,
                    style = when {
                        row.heading -> heading
                        row.indent && shown.text.firstOrNull()?.isWhitespace() == false -> indented
                        else -> textStyle
                    },
                    onTextLayout = { layouts[row.start] = MeasuredPassage(shown, it) },
                )
            }
        }
    }

    LaunchedEffect(state) {
        // Restore against the actual line breaks of this screen, including after a font change.
        val row = window.passages[initialIndex]
        val offset = (target.toLong() - row.start).coerceIn(0L, row.text.length.toLong()).toInt()
        if (offset > 0 && images?.get(row.start) == null) {
            val (shown, layout) = snapshotFlow { layouts[row.start] }.filterNotNull().first()
            val line = layout.getLineForOffset(shown.displayOffset(offset))
            if (line > 0) {
                val top = if (row.hasTopSpacing) headingPaddingPx else 0
                state.scrollToItem(initialIndex, top + layout.getLineTop(line).roundToInt())
            }
        }
        var initialLine: Double? = null
        var moved = false
        snapshotFlow {
            val first = state.layoutInfo.visibleItemsInfo.firstOrNull() ?: return@snapshotFlow null
            val start = first.key as Long
            val visible = window.passages.getOrNull(first.index)?.takeIf { it.start == start }
                ?: return@snapshotFlow null
            val position = when {
                !state.canScrollForward && window.lastBlock && state.canScrollBackward -> page.book.document.charCount.toDouble()
                images?.get(start) != null -> start.toDouble()
                else -> {
                    val (shown, measured) = layouts[start] ?: return@snapshotFlow null
                    val top = if (visible.hasTopSpacing) headingPaddingPx else 0
                    val line = measured.getLineForVerticalPosition((-first.offset - top).coerceAtLeast(0) + 1f)
                    (start + shown.sourceOffset(measured.getLineStart(line))).toDouble()
                }
            }
            val block = visible.block.takeIf { window.needsRefill(it, state.isScrollInProgress) }
            block to position
        }.filterNotNull().collect { (block, position) ->
            if (initialLine == null) initialLine = position
            // Reflow may put the saved character midway along a line or anywhere on
            // the last screen. Merely fitting the final paragraph does not mean 100%.
            if (initialLine != position) moved = true
            model.visible(page.revision, block, if (moved) position else target)
        }
    }
}

private class WindowAnchor(var first: Long)

private data class MeasuredPassage(val shown: DisplayText, val layout: TextLayoutResult)
