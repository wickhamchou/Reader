package com.wh.reader.core.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser

// Both drawings share a 184 × 138 viewport. Parse paths once per size/palette, not per frame.
private fun path(data: String) = PathParser().parsePathString(data).toPath()

@Composable
fun BookIllustration(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Spacer(modifier.drawWithCache {
        val halo = path("M25 77 C7 29 64 5 92 9 C140 13 180 35 162 84 C141 135 46 136 25 77Z")
        val cover = path("M34 51 Q63 47 92 62 Q121 47 150 51 Q154 51 154 56 V105 Q154 110 149 110 Q120 107 96 118 Q92 120 88 118 Q64 107 35 110 Q30 110 30 105 V56 Q30 51 34 51Z")
        val left = path("M40 43 Q40 39 44 39 Q73 36 92 52 V111 Q71 98 43 100 Q40 100 40 97Z")
        val right = path("M144 42 Q144 38 140 38 Q112 36 92 52 V111 Q114 97 141 100 Q144 100 144 97Z")
        val page = path("M92 52 Q103 34 124 27 Q127 26 127 30 V87 Q104 94 92 111Z")
        val ribbon = path("M54 38 Q60 38 67 40 V72 L60.5 67 L54 71Z")
        val star = path("M150 13 Q151 23 161 24 Q151 25 150 35 Q149 25 139 24 Q149 23 150 13Z")
        onDrawBehind {
            scale(size.width / 184f, size.height / 138f, pivot = Offset.Zero) {
                drawPath(halo, colors.secondaryContainer)
                drawPath(cover, colors.primary)
                drawPath(left, colors.surfaceBright)
                drawPath(right, colors.primaryContainer)
                drawPath(page, colors.surfaceBright)
                drawPath(ribbon, colors.tertiary)
                drawPath(star, colors.tertiary)
                drawCircle(colors.primary, 3.5f, Offset(26f, 34f))
                drawLine(colors.primary, Offset(92f, 52f), Offset(92f, 110f), 2f, StrokeCap.Round)
            }
        }
    })
}

@Composable
fun HistoryIllustration(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Spacer(modifier.drawWithCache {
        val ribbon = path("M47 41 Q47 37 51 37 H73 V98 L60 90 L47 98Z")
        val star = path("M42 14 Q43 23 52 24 Q43 25 42 34 Q41 25 32 24 Q41 23 42 14Z")
        onDrawBehind {
            scale(size.width / 184f, size.height / 138f, pivot = Offset.Zero) {
                val face = Offset(102f, 72f)
                drawCircle(colors.secondaryContainer, 59f, Offset(88f, 67f))
                drawCircle(colors.primary, 50f, face)
                drawCircle(colors.surfaceBright, 41f, face)
                drawPath(ribbon, colors.tertiary)
                drawPath(star, colors.tertiary)
                drawCircle(colors.primary, 3.5f, Offset(155f, 35f))
                drawCircle(colors.secondaryContainer, 34f, face, style = Stroke(2f))
                drawLine(colors.primary, face, Offset(102f, 51f), 5f, StrokeCap.Round)
                drawLine(colors.primary, face, Offset(119f, 82f), 5f, StrokeCap.Round)
                drawCircle(colors.primary, 4.5f, face)
            }
        }
    })
}
