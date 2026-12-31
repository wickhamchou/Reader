package com.wh.reader.feature.reader

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints

@Composable
internal fun ReaderParagraph(
    text: AnnotatedString,
    width: Int,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    // Compose Justify expands spaces between words. Han paragraphs need inter-character
    // spacing instead. Keep a single selectable Text with its original clipboard contents.
    val han = style.textAlign == TextAlign.Justify && text.text.any { Character.isIdeographic(it.code) }
    val paragraphStyle = if (han) style.copy(textAlign = TextAlign.Start) else style
    val paragraph = if (han) {
        val measurer = rememberTextMeasurer(cacheSize = 0)
        val density = LocalDensity.current
        remember(measurer, text, width, paragraphStyle) {
            val lines = measurer.measure(text, paragraphStyle, constraints = Constraints.fixedWidth(width))
            buildAnnotatedString {
                append(text)
                for (line in 0 until lines.lineCount - 1) {
                    val start = lines.getLineStart(line)
                    val end = lines.getLineEnd(line, visibleEnd = true)
                    val count = text.text.codePointCount(start, end)
                    val right = lines.getLineRight(line)
                    // Avoid stretching a short fragment before a long Latin word. Leave a
                    // fractional pixel for rounding so the last glyph doesn't wrap again.
                    if (count < 2 || right < width * .5f || right >= width - .5f) continue
                    val spacing = with(density) {
                        val extra = ((width - right - .5f) / count).coerceAtMost(style.fontSize.toPx() / 2f)
                        (style.letterSpacing.toPx() + extra).toSp()
                    }
                    addStyle(SpanStyle(letterSpacing = spacing), start, end)
                }
            }
        }
    } else text
    Text(paragraph, modifier, color = color, style = paragraphStyle, onTextLayout = onTextLayout)
}
