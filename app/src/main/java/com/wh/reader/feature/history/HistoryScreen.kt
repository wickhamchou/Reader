package com.wh.reader.feature.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wh.reader.R
import com.wh.reader.ReaderApplication
import com.wh.reader.core.ui.EmptyState
import com.wh.reader.core.ui.HistoryIllustration
import com.wh.reader.core.ui.PageHeader
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.database.HistoryRecord
import java.time.LocalDate

@Composable
fun HistoryScreen(onRead: (Long) -> Unit, onReturnToLibrary: () -> Unit) {
    val app = LocalContext.current.applicationContext as ReaderApplication
    val model = viewModel { HistoryViewModel(app.library, app.settings) }
    val history by model.history.collectAsStateWithLifecycle()
    val failed by model.removalFailed.collectAsStateWithLifecycle()
    val snacks = remember { SnackbarHostState() }
    var removeId by rememberSaveable { mutableStateOf<Long?>(null) }
    var clearAll by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            PageHeader(R.string.history, actions = {
                if (history.days.isNotEmpty()) {
                    HistorySort(history.newestFirst, model::sort)
                    IconButton(onClick = hapticClick { clearAll = true }) {
                        Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.history_clear))
                    }
                }
            })
        },
        snackbarHost = { SnackbarHost(snacks) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            when {
                history.loading -> CircularProgressIndicator()
                history.failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.history_load_error))
                    TextButton(onClick = hapticClick(model::retry)) { Text(stringResource(R.string.library_retry)) }
                }
                history.days.isEmpty() -> EmptyHistory(onReturnToLibrary)
                else -> key(history.newestFirst) {
                    HistoryList(history, onRead, onRemove = { removeId = it })
                }
            }
        }
    }

    if (failed) {
        val message = stringResource(R.string.history_remove_error)
        LaunchedEffect(message) {
            snacks.showSnackbar(message)
            model.removalFailed.value = false
        }
    }
    if ((clearAll || removeId != null) && !history.loading) {
        val dismiss = { clearAll = false; removeId = null }
        val record = removeId?.let { id ->
            history.days.values.asSequence().flatten().firstOrNull { it.id == id }
        }
        if (history.days.isEmpty() || (!clearAll && record == null)) {
            LaunchedEffect(Unit) { dismiss() }
        } else {
            ConfirmRemoval(record, onDismiss = dismiss, onConfirm = {
                model.remove(record?.id)
                dismiss()
            })
        }
    }
}

@Composable
private fun HistorySort(newestFirst: Boolean, onSort: (Boolean) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = hapticClick { expanded = true }) {
            Icon(painterResource(R.drawable.ic_sort), stringResource(R.string.library_sort))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (recent in listOf(true, false)) {
                val label = if (recent) R.string.history_sort_newest else R.string.history_sort_oldest
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    modifier = Modifier.semantics { selected = recent == newestFirst },
                    trailingIcon = {
                        if (recent == newestFirst) Icon(painterResource(R.drawable.ic_book_check), null)
                    },
                    onClick = hapticClick {
                        expanded = false
                        onSort(recent)
                    },
                )
            }
        }
    }
}

@Composable
private fun HistoryList(history: HistoryState, onRead: (Long) -> Unit, onRemove: (Long) -> Unit) {
    val today = LocalDate.now()
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        history.days.forEach { (date, records) ->
            item(key = date.toString(), contentType = "day") {
                val label = when {
                    date == today -> stringResource(R.string.history_today)
                    date == today.minusDays(1) -> stringResource(R.string.history_yesterday)
                    date.year == today.year -> stringResource(R.string.history_date, date.monthValue, date.dayOfMonth)
                    else -> stringResource(R.string.history_full_date, date.year, date.monthValue, date.dayOfMonth)
                }
                Text(
                    label,
                    modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            itemsIndexed(records, key = { _, it -> it.id }, contentType = { _, _ -> "visit" }) { index, record ->
                val book = record.book
                SegmentedListItem(
                    onClick = hapticClick { onRead(book.id) },
                    shapes = ListItemDefaults.segmentedShapes(index, records.size),
                    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 10.dp),
                ) {
                    ReadingTimeline(record, showTotal = history.latestVisitByBook[book.id] == record.id) {
                        IconButton(
                            onClick = hapticClick { onRemove(record.id) },
                            modifier = Modifier.testTag("history-remove-${record.id}"),
                        ) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.history_remove_label, book.title))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmRemoval(record: HistoryRecord?, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (record == null) R.string.history_clear_title else R.string.history_remove_title)) },
        text = {
            val message = if (record == null) stringResource(R.string.history_clear_message)
            else stringResource(R.string.history_remove_message, record.book.title)
            Text(message)
        },
        confirmButton = {
            TextButton(onClick = hapticClick(onConfirm)) {
                Text(
                    stringResource(if (record == null) R.string.history_clear else R.string.history_remove),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = { TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) } },
    )
}

@Composable
private fun EmptyHistory(onReturnToLibrary: () -> Unit) {
    EmptyState(
        title = R.string.history_empty,
        hint = R.string.history_empty_hint,
        illustration = { HistoryIllustration(it) },
        action = {
            FilledTonalButton(onClick = hapticClick(onReturnToLibrary)) {
                Icon(
                    painterResource(R.drawable.ic_auto_stories),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.back_to_library))
            }
        },
    )
}
