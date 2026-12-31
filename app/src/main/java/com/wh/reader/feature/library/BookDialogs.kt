package com.wh.reader.feature.library

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.wh.reader.R
import com.wh.reader.core.ui.BookCover
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.database.Book
import com.wh.reader.data.datasource.formats.formatLabel
import com.wh.reader.data.datasource.formats.pageCount

@Composable
fun BookDetails(
    book: Book,
    available: Boolean?,
    onRename: () -> Unit,
    onAssign: () -> Unit,
    onDelete: () -> Unit,
    onReimport: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerHigh) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.book_details_title),
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    IconButton(onClick = hapticClick(onDismiss)) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                    }
                }
                BookMetadata(book)
                HorizontalDivider()
                when (available) {
                    null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    true -> {
                        Text(
                            text = stringResource(R.string.book_excerpt),
                            color = colors.primary,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = book.entry.preview,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    false -> {
                        Text(
                            text = stringResource(R.string.book_file_missing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.error,
                        )
                        Button(onClick = hapticClick(onReimport), modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.book_restore_original))
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = hapticClick(onDelete)) {
                        Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(18.dp), colors.error)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.book_remove), color = colors.error)
                    }
                    TextButton(onClick = hapticClick(onAssign)) { Text(stringResource(R.string.shelf_assign)) }
                    FilledTonalButton(onClick = hapticClick(onRename)) {
                        Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.book_rename))
                    }
                }
            }
        }
    }
}

@Composable
private fun BookMetadata(book: Book) {
    val entry = book.entry
    val context = LocalContext.current
    val imported = remember(context, entry.importTime) {
        DateUtils.formatDateTime(
            context,
            entry.importTime,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME,
        )
    }
    val typography = MaterialTheme.typography
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        BookCover(book, Modifier.width(72.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(book.title, style = typography.titleMedium)
            Text(
                text = stringResource(
                    R.string.book_format_size,
                    entry.formatLabel,
                    Formatter.formatFileSize(context, entry.fileSize),
                ),
                style = typography.bodyMedium,
                color = secondary,
            )
            Text(
                text = entry.pageCount?.let { stringResource(R.string.book_pages_count, it) }
                    ?: stringResource(R.string.book_character_count, entry.charCount),
                style = typography.bodyMedium,
                color = secondary,
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.book_source_name, entry.sourceName),
            style = typography.bodyMedium,
            color = secondary,
        )
        Text(
            text = stringResource(R.string.book_import_time, imported),
            style = typography.bodyMedium,
            color = secondary,
        )
    }
}

@Composable
fun RenameBook(book: Book, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTextFieldState(book.title, TextRange(0, book.title.length))
    val title = state.text.toString().trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_rename)) },
        text = {
            OutlinedTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.book_name)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { if (title.isNotEmpty()) onSave(title) },
                isError = title.isEmpty(),
                supportingText = {
                    if (title.isEmpty()) Text(stringResource(R.string.book_name_empty))
                },
            )
        },
        confirmButton = {
            TextButton(onClick = hapticClick { onSave(title) }, enabled = title.isNotEmpty()) {
                Text(stringResource(R.string.book_dialog_save))
            }
        },
        dismissButton = { TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) } },
    )
}

@Composable
fun ConfirmRemoval(books: List<Book>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_remove_question)) },
        text = {
            Text(
                text = if (books.size == 1) {
                    stringResource(R.string.book_remove_single, books.first().title)
                } else {
                    stringResource(R.string.book_remove_multiple, books.size)
                },
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = hapticClick(onConfirm), enabled = books.isNotEmpty()) {
                Text(stringResource(R.string.book_remove), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) } },
    )
}
