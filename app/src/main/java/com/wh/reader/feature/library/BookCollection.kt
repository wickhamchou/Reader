package com.wh.reader.feature.library

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.BookCover
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.database.Book

@Composable
fun BookCollection(
    books: List<Book>,
    state: LazyGridState,
    grid: Boolean,
    showCovers: Boolean,
    selected: Set<Long>,
    onOpen: (Book) -> Unit,
    onLongPress: (Book) -> Unit,
    onManage: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    val compactGrid = grid && !showCovers
    val fontScale = LocalDensity.current.fontScale
    // Keep two covers visible at 320 dp even when the title below uses large system text.
    val minWidth = if (compactGrid) 144.dp * fontScale.coerceIn(1f, 1.6f)
    else 100.dp * fontScale.coerceIn(1f, 1.36f)
    val selecting = selected.isNotEmpty()
    LazyVerticalGrid(
        state = state,
        columns = if (grid) GridCells.Adaptive(minWidth) else GridCells.Fixed(1),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (grid && showCovers) 16.dp else 8.dp),
    ) {
        items(books, key = { it.id }) { book ->
            val checked = book.id in selected
            val item = Modifier
                .fillMaxWidth()
                .clip(if (compactGrid) MaterialTheme.shapes.large else MaterialTheme.shapes.small)
                .semantics { if (selecting) this.selected = checked }
                .combinedClickable(
                    role = Role.Button,
                    onClick = hapticClick { onOpen(book) },
                    onClickLabel = when {
                        checked -> stringResource(R.string.book_unselect)
                        selecting -> stringResource(R.string.book_select)
                        else -> null
                    },
                    onLongClick = { onLongPress(book) },
                    onLongClickLabel = stringResource(if (checked) R.string.book_unselect else R.string.book_select),
                )
            if (grid && showCovers) {
                Column(item, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box {
                        BookCover(book, Modifier.fillMaxWidth())
                        BookAction(
                            book, selecting, checked, onManage,
                            modifier = Modifier.align(Alignment.BottomEnd),
                        )
                    }
                    BookLabel(book, grid = true)
                }
            } else {
                val row = if (compactGrid) {
                    val colors = MaterialTheme.colorScheme
                    item.background(if (checked) colors.secondaryContainer else colors.surfaceContainerLow)
                        .padding(start = 12.dp, top = 10.dp, bottom = 10.dp)
                } else {
                    item.padding(vertical = 4.dp)
                }
                Row(row, verticalAlignment = Alignment.CenterVertically) {
                    if (showCovers) BookCover(book, Modifier.width(56.dp))
                    BookLabel(
                        book, grid = grid,
                        modifier = Modifier.weight(1f).padding(start = if (showCovers) 16.dp else 0.dp),
                    )
                    BookAction(book, selecting, checked, onManage)
                }
            }
        }
    }
}

@Composable
private fun BookAction(
    book: Book,
    selecting: Boolean,
    checked: Boolean,
    onManage: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    if (selecting) {
        // The entire book toggles selection, so the indicator needs no separate touch target.
        Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(if (checked) colors.primary else colors.surface, CircleShape)
                    .border(2.dp, if (checked) colors.surface else colors.outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) {
                    Icon(painterResource(R.drawable.ic_book_check), null, Modifier.size(20.dp), colors.onPrimary)
                }
            }
        }
    } else {
        IconButton(onClick = hapticClick { onManage(book) }, modifier = modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_book_more),
                contentDescription = stringResource(R.string.book_manage_title, book.title),
                modifier = Modifier.background(colors.surface, CircleShape).padding(4.dp).size(20.dp),
                tint = colors.onSurface,
            )
        }
    }
}

@Composable
private fun BookLabel(book: Book, grid: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val progress = stringResource(R.string.book_progress_percent, (book.progress.coerceIn(0f, 1f) * 100).toInt())
    val time = remember(book.lastReadTime, grid, context) {
        book.lastReadTime?.let {
            val flags = when {
                !grid -> DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE
                DateUtils.isToday(it) -> DateUtils.FORMAT_SHOW_TIME
                else -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE
            }
            DateUtils.formatDateTime(context, it, flags)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (grid) 2.dp else 6.dp)) {
        Text(
            text = book.title,
            style = if (grid) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = when {
                time != null -> stringResource(R.string.book_progress_time, progress, time)
                book.progress > 0f -> progress
                else -> stringResource(R.string.book_unread)
            },
            style = if (grid) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
