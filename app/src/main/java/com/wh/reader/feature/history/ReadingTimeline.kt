package com.wh.reader.feature.history

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.BookCover
import com.wh.reader.data.database.HistoryRecord
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun ReadingTimeline(record: HistoryRecord, showTotal: Boolean, removeButton: @Composable () -> Unit) {
    val book = record.book
    val hasTotal = showTotal && record.totalReadingTime > 0
    val zone = ZoneId.systemDefault()
    val last = remember(book.lastReadTime, zone) {
        Instant.ofEpochMilli(book.lastReadTime).atZone(zone)
    }
    val opened = remember(record.openedAt, zone) {
        Instant.ofEpochMilli(record.openedAt).atZone(zone)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BookCover(book.title, book.fingerprint, Modifier.width(32.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (hasTotal || record.duration > 0) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        if (record.duration > 0) Duration(R.string.history_visit, record.duration)
                        if (hasTotal) Duration(R.string.history_total, record.totalReadingTime)
                    }
                }
            }
            removeButton()
        }
        Column(Modifier.padding(end = 14.dp, top = 6.dp)) {
            Event(last.format(clock), book.progress, showLastSaved = !record.closed)
            val time = if (opened.toLocalDate() == last.toLocalDate()) opened.format(clock)
            else stringResource(R.string.history_cross_day, opened.monthValue, opened.dayOfMonth, opened.format(clock))
            Event(time, record.openedProgress, connectsAbove = true)
        }
    }
}

@Composable
private fun Duration(@StringRes label: Int, millis: Long) {
    val seconds = millis / 1000
    val value = when {
        seconds == 0L -> stringResource(R.string.history_duration_short)
        seconds < 60 -> stringResource(R.string.history_duration_seconds, seconds)
        seconds < 3600 -> stringResource(R.string.history_duration_minutes, seconds / 60)
        else -> stringResource(R.string.history_duration_hours, seconds / 3600, seconds / 60 % 60)
    }
    Text(
        stringResource(label, value),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Event(
    time: String,
    progress: Float,
    connectsAbove: Boolean = false,
    showLastSaved: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).drawBehind {
            // Each row draws its own half of the connector, including when enlarged text wraps.
            val x = if (layoutDirection == LayoutDirection.Ltr) 16.dp.toPx() else size.width - 16.dp.toPx()
            val dot = Offset(x, center.y)
            val radius = 4.dp.toPx()
            val stroke = 2.dp.toPx()
            if (connectsAbove) {
                drawLine(colors.outlineVariant, Offset(x, 0f), Offset(x, dot.y - radius), stroke)
                drawCircle(colors.primary, radius, dot, style = Stroke(stroke))
            } else {
                drawLine(colors.outlineVariant, dot, Offset(x, size.height), stroke)
                drawCircle(colors.primary, radius + stroke / 2, dot)
            }
        }.padding(start = 44.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val spokenTime = when {
                connectsAbove -> stringResource(R.string.history_start_time, time)
                showLastSaved -> time
                else -> stringResource(R.string.history_end_time, time)
            }
            Text(
                time,
                modifier = Modifier.clearAndSetSemantics { contentDescription = spokenTime },
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            )
            if (showLastSaved) {
                Text(
                    stringResource(R.string.history_saved),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Text(
            stringResource(R.string.book_progress_percent, (progress.coerceIn(0f, 1f) * 100).toInt()),
            style = MaterialTheme.typography.titleSmall,
            color = if (connectsAbove) colors.onSurfaceVariant else colors.primary,
        )
    }
}
