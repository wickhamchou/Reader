package com.wh.reader.feature.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wh.reader.R
import com.wh.reader.core.designsystem.ReadingFont
import com.wh.reader.core.designsystem.ReadingStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

private val HeadingPadding = 12.dp
private val Passage.hasTopSpacing get() = heading && start != 0L

internal fun ReadingStyle.bodyStyle() = TextStyle(
    fontFamily = if (font == ReadingFont.Custom) customFont?.family else font.family,
    fontSize = size.sp,
    fontWeight = FontWeight(weight),
    lineHeight = (size * lineHeight).sp,
    letterSpacing = letterSpacing.sp,
    textAlign = align.alignment,
)

internal fun TextStyle.indented(style: ReadingStyle) = copy(textIndent = TextIndent(firstLine = style.indent.em))

@Composable
internal fun Modifier.readingMargins(style: ReadingStyle): Modifier {
    // System bars overlay the page. Only the reader margins reserve vertical space.
    val bars = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    return windowInsetsPadding(bars.only(WindowInsetsSides.Horizontal))
        .absolutePadding(
            left = style.leftMargin.dp, top = style.topMargin.dp,
            right = style.rightMargin.dp, bottom = style.bottomMargin.dp,
        )
}

@Composable
internal fun ReaderText(
    page: ReaderPage,
    style: ReadingStyle,
    ink: Color,
    model: ReaderViewModel,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggle by rememberUpdatedState(onToggle)
    val label = stringResource(R.string.reader_toggle)
    BoxWithConstraints(
        modifier = modifier
            .semantics { onClick(label) { toggle(); true } }
            .pointerInput(Unit) {
                // Observe taps without taking the pointer away from selection or scrolling.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    if (up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
                        (up.position - down.position).getDistance() < viewConfiguration.touchSlop
                    ) toggle()
                }
            }
            .readingMargins(style),
    ) {
        val textStyle = style.bodyStyle()
        key(page.revision, constraints, LocalDensity.current, textStyle, style.indent, style.paragraphSpacing) {
            PassageList(page, model, textStyle, style, ink)
        }
    }
}

@Composable
private fun PassageList(
    page: ReaderPage, model: ReaderViewModel, textStyle: TextStyle, style: ReadingStyle, ink: Color,
) {
    val window by rememberUpdatedState(page.window)
    val target = remember { model.position.value }
    val initialIndex = remember { window.indexAt(target) }
    val state = remember { LazyListState(initialIndex) }
    val layouts = remember { mutableStateMapOf<Long, TextLayoutResult>() }
    val headingPaddingPx = with(LocalDensity.current) { HeadingPadding.roundToPx() }
    // LazyColumn looks up stable keys in a small range around the old index. Evicting a
    // whole block can move that index by hundreds of short paragraphs, outside that range.
    // Rebase before the list remeasures, retaining both the paragraph and its pixel offset.
    val applied = remember { WindowAnchor(page.window.passages.first().start) }
    SideEffect {
        val next = page.window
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

    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().testTag("reader-text"), state = state) {
            items(page.window.passages, key = { it.start }) { row ->
                DisposableEffect(row.start) { onDispose { layouts.remove(row.start) } }
                val annotated = remember(row, page.match, highlight) {
                    buildAnnotatedString {
                        append(row.text)
                        page.match?.let {
                            val from = maxOf(it.start, row.start)
                            val end = minOf(it.start + it.length, row.start + row.text.length)
                            if (from < end) addStyle(highlight, (from - row.start).toInt(), (end - row.start).toInt())
                        }
                    }
                }
                // Spacing separates passages, never the first or last line from the screen edge.
                val last = page.window.lastBlock && row.start == page.window.passages.last().start
                val after = if (row.paragraphEnd) style.paragraphSpacing.dp else 0.dp
                Text(
                    annotated,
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
                        row.indent && row.text.firstOrNull()?.isWhitespace() == false -> indented
                        else -> textStyle
                    },
                    onTextLayout = { layouts[row.start] = it },
                )
            }
        }
    }

    LaunchedEffect(state) {
        // Restore against the actual line breaks of this screen, including after a font change.
        val row = window.passages[initialIndex]
        val layout = snapshotFlow { layouts[row.start] }.filterNotNull().first()
        val offset = (target - row.start).coerceIn(0L, row.text.length.toLong()).toInt()
        if (offset > 0) {
            val line = layout.getLineForOffset(offset)
            if (line > 0) {
                val top = if (row.hasTopSpacing) headingPaddingPx else 0
                state.scrollToItem(initialIndex, top + layout.getLineTop(line).roundToInt())
            }
        }
        var initialLine: Long? = null
        var moved = false
        snapshotFlow {
            val first = state.layoutInfo.visibleItemsInfo.firstOrNull() ?: return@snapshotFlow null
            val start = first.key as Long
            val visible = window.passages.getOrNull(first.index)?.takeIf { it.start == start }
                ?: return@snapshotFlow null
            val measured = layouts[start] ?: return@snapshotFlow null
            val top = if (visible.hasTopSpacing) headingPaddingPx else 0
            val line = measured.getLineForVerticalPosition((-first.offset - top).coerceAtLeast(0) + 1f)
            val position = if (!state.canScrollForward && window.lastBlock && state.canScrollBackward) {
                page.book.document.charCount
            } else start + measured.getLineStart(line)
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
