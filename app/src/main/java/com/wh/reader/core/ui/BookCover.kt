package com.wh.reader.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wh.reader.data.database.Book

@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier) {
    BookCover(book.title, book.fingerprint, modifier)
}

@Composable
internal fun BookCover(title: String, fingerprint: String, modifier: Modifier = Modifier) {
    // The fingerprint keeps the jacket stable across renames and sorting changes.
    val seed = fingerprint.hashCode().ushr(1)
    val colors = MaterialTheme.colorScheme
    val (paper, ink) = when (seed % 5) {
        0 -> colors.primaryContainer to colors.onPrimaryContainer
        1 -> colors.secondaryContainer to colors.onSecondaryContainer
        2 -> colors.tertiaryContainer to colors.onTertiaryContainer
        3 -> colors.primary to colors.onPrimary
        else -> colors.tertiary to colors.onTertiary
    }
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(MaterialTheme.shapes.small)
            .clearAndSetSemantics {} // The adjacent label already announces the full title.
            .drawWithCache {
                // A 100 × 150 jacket: pressed spine, sun and two sweeping contour lines.
                val sun = Offset(26f + (seed / 5) % 32, 100f)
                val crest = 104f + (seed / 160) % 16
                val ridge = Path().apply {
                    moveTo(0f, 125f)
                    cubicTo(35f, crest, 63f, 140f, 100f, 94f)
                    lineTo(100f, 150f)
                    lineTo(0f, 150f)
                    close()
                }
                val slope = Path().apply {
                    moveTo(0f, 102f)
                    cubicTo(25f, crest, 55f, 143f, 100f, 130f)
                    lineTo(100f, 150f)
                    lineTo(0f, 150f)
                    close()
                }
                onDrawBehind {
                    drawRect(paper)
                    scale(size.width / 100f, size.height / 150f, Offset.Zero) {
                        drawCircle(ink.copy(alpha = 0.72f), 8f, sun)
                        drawPath(ridge, ink.copy(alpha = 0.16f))
                        drawPath(slope, ink.copy(alpha = 0.22f))
                        drawRect(ink.copy(alpha = 0.12f), size = Size(7f, 150f))
                        drawLine(ink.copy(alpha = 0.28f), Offset(9f, 0f), Offset(9f, 150f))
                        drawLine(ink, Offset(45f, 84f), Offset(63f, 84f), 1.2f)
                    }
                }
            },
        contentAlignment = BiasAlignment(0.36f, -0.62f),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(0.76f).fillMaxHeight(0.44f),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
                color = ink,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                lineHeight = 1.22.em,
                autoSize = TextAutoSize.StepBased(9.sp, 21.sp, 2.sp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
