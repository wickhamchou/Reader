package com.wh.reader.feature.library

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wh.reader.R
import com.wh.reader.ReaderApplication
import com.wh.reader.core.ui.BookIllustration
import com.wh.reader.core.ui.EmptyState
import com.wh.reader.core.ui.PageHeader
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.database.Book
import kotlinx.coroutines.launch

private enum class Panel { Import, Details, Rename, Remove, CreateShelf, RenameShelf, DeleteShelf, Assign }

@Composable
fun LibraryScreen(onRead: (Long) -> Unit) {
    val application = LocalContext.current.applicationContext as ReaderApplication
    val model = viewModel {
        LibraryViewModel(application.library, application.shelves, application.settings, createSavedStateHandle())
    }
    val shelf by model.shelf.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val selection by model.selected.collectAsStateWithLifecycle()
    val pager = rememberPagerState { shelf.pages.size }
    val scope = rememberCoroutineScope()
    val active = pager.currentPage.coerceAtMost(shelf.pages.lastIndex)
    val page = shelf.pages[active]
    val created by model.newShelfId.collectAsStateWithLifecycle()
    LaunchedEffect(created, shelf.pages.size) {
        val index = shelf.pages.indexOfFirst { it.id == created }
        if (index > 0) {
            pager.scrollToPage(index)
            model.newShelfId.compareAndSet(created, null)
        }
    }
    val selected = remember(selection, page.books) {
        if (selection.isEmpty()) emptySet()
        else page.books.mapNotNullTo(mutableSetOf()) { it.id.takeIf(selection::contains) }
    }
    var focusSearch by remember { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var focusedId by rememberSaveable { mutableStateOf<Long?>(null) }
    val snacks = remember { SnackbarHostState() }
    val chooseFile: () -> Unit = { panel = Panel.Import }
    val details: (Book) -> Unit = {
        focusedId = it.id
        panel = Panel.Details
    }
    BackHandler(selected.isNotEmpty() || query != null) {
        if (selected.isNotEmpty()) model.clearSelection() else model.query.value = null
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snacks) },
        topBar = {
            when {
                selected.isNotEmpty() -> SelectionToolbar(
                    count = selected.size,
                    allSelected = selected.size == page.books.size,
                    onClose = model::clearSelection,
                    onSelectAll = {
                        if (selected.size == page.books.size) model.clearSelection() else model.selectAll(page)
                    },
                    onAssign = {
                        focusedId = null
                        panel = Panel.Assign
                    },
                    onRemove = {
                        focusedId = null
                        panel = Panel.Remove
                    },
                )
                query != null -> SearchToolbar(
                    query = query.orEmpty(),
                    requestFocus = focusSearch,
                    onFocused = { focusSearch = false },
                    onChange = { model.query.value = it },
                )
                shelf.loading || shelf.failed -> PageHeader(R.string.library)
                else -> LibraryToolbar(
                    count = shelf.total,
                    grid = shelf.grid,
                    order = shelf.order,
                    onLayout = model::toggleLayout,
                    onSearch = {
                        focusSearch = true
                        model.query.value = ""
                    },
                    onSort = model::sortBy,
                    onNewShelf = { panel = Panel.CreateShelf },
                    showTabs = shelf.pages.size > 1,
                )
            }
        },
        floatingActionButton = {
            if (page.books.isNotEmpty() && query == null && selected.isEmpty()) {
                FloatingActionButton(onClick = hapticClick(chooseFile)) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.library_import))
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            when {
                shelf.loading -> CircularProgressIndicator()
                shelf.failed -> {
                    Text(stringResource(R.string.library_load_error))
                    TextButton(onClick = hapticClick(model::retry)) { Text(stringResource(R.string.library_retry)) }
                }
                else -> {
                    if (shelf.pages.size > 1 && selected.isEmpty()) {
                        ShelfTabs(
                            pages = shelf.pages, active = active,
                            onSelect = { scope.launch { pager.animateScrollToPage(it) } },
                            onRename = { panel = Panel.RenameShelf },
                            onRemove = { panel = Panel.DeleteShelf },
                            canManage = query == null,
                        )
                    }
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize().testTag("shelf-pager"),
                        key = { shelf.pages[it].id },
                        userScrollEnabled = selected.isEmpty(),
                    ) { index ->
                        val books = shelf.pages[index].books
                        // Each shelf keeps separate browse/search positions when paging.
                        val browseState = key(shelf.order) { rememberLazyGridState() }
                        val resultsState = key(shelf.search) { rememberLazyGridState() }
                        when {
                            books.isNotEmpty() -> BookCollection(
                                books = books,
                                state = if (shelf.search == null) browseState else resultsState,
                                grid = shelf.grid,
                                showCovers = shelf.showCovers,
                                selected = selected,
                                onOpen = { if (selected.isEmpty()) onRead(it.id) else model.toggle(it.id) },
                                onLongPress = { model.toggle(it.id) },
                                onManage = details,
                                modifier = Modifier.fillMaxSize().testTag("shelf-books-${shelf.pages[index].id}"),
                            )
                            query != null -> Column(
                                Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) { Text(stringResource(R.string.library_no_match)) }
                            else -> EmptyShelf(index == 0, chooseFile)
                        }
                    }
                }
            }
        }
    }

    val focused = focusedId?.let { id -> page.books.find { it.id == id } }
    val dismiss = { panel = null }
    val launchPicker = rememberDocumentPicker(model, page.id.takeIf { it != 0L })
    when (panel) {
        Panel.CreateShelf, Panel.RenameShelf, Panel.Assign -> if (!shelf.loading) {
            val rename = page.takeIf { panel == Panel.RenameShelf }
            val ids = if (panel == Panel.Assign) focused?.let { setOf(it.id) } ?: selected else emptySet()
            if (panel == Panel.Assign && ids.isEmpty()) {
                LaunchedEffect(Unit) { dismiss() }
            } else {
                EditShelves(
                    pages = shelf.pages, rename = rename, ids = ids,
                    onSave = { changes, name ->
                        if (rename != null && name != null) model.renameShelf(rename.id, name)
                        else model.assign(ids, changes, name)
                        dismiss()
                    },
                    onDismiss = dismiss,
                )
            }
        }
        Panel.DeleteShelf -> if (!shelf.loading) {
            DeleteShelf(page.name, onConfirm = {
                model.removeShelf(page.id)
                dismiss()
            }, onDismiss = dismiss)
        }
        Panel.Import -> ImportOptions(onChoose = { encoding ->
            dismiss()
            launchPicker(encoding, null)
        }, onDismiss = dismiss)
        Panel.Details -> if (focused != null) {
            val available by produceState<Boolean?>(null, focused.entry.directory) {
                value = model.available(focused)
            }
            BookDetails(
                book = focused,
                available = available,
                onAssign = { panel = Panel.Assign },
                onRename = { panel = Panel.Rename },
                onDelete = { panel = Panel.Remove },
                onReimport = {
                    dismiss()
                    launchPicker(null, focused.fingerprint)
                },
                onDismiss = dismiss,
            )
        }
        Panel.Rename -> if (focused != null) {
            RenameBook(focused, onSave = {
                model.rename(focused.id, it)
                dismiss()
            }, onDismiss = dismiss)
        }
        Panel.Remove -> if (!shelf.loading) {
            val targets = if (focusedId != null) listOfNotNull(focused) else page.books.filter { it.id in selected }
            if (targets.isEmpty()) {
                LaunchedEffect(Unit) { dismiss() }
            } else {
                ConfirmRemoval(targets, onConfirm = {
                    model.remove(targets.mapTo(mutableSetOf()) { it.id })
                    dismiss()
                }, onDismiss = dismiss)
            }
        }
        null -> Unit
    }
    LibraryFeedback(model, snacks)
}

@Composable
private fun EmptyShelf(all: Boolean, chooseFile: () -> Unit) {
    EmptyState(
        title = if (all) R.string.library_empty else R.string.shelf_empty,
        hint = if (all) R.string.library_empty_hint else R.string.shelf_empty_hint,
        illustration = { BookIllustration(it) },
        action = {
            Button(onClick = hapticClick(chooseFile)) {
                Icon(painterResource(R.drawable.ic_add), null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.library_import))
            }
        },
    )
}

@Composable
private fun rememberDocumentPicker(model: LibraryViewModel, currentShelf: Long?): (String?, String?) -> Unit {
    var encoding by rememberSaveable { mutableStateOf<String?>(null) }
    var fingerprint by rememberSaveable { mutableStateOf<String?>(null) }
    var target by rememberSaveable { mutableStateOf<Long?>(null) }
    val multiple = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
        model.importFiles(uris, encoding, null, target)
    }
    val repair = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) model.importFiles(listOf(uri), null, fingerprint)
    }
    return { charset, expected ->
        encoding = charset
        fingerprint = expected
        target = currentShelf
        // SAF providers may assign no specific MIME type to e-books and archives.
        val types = arrayOf("*/*")
        try {
            if (expected == null) multiple.launch(types) else repair.launch(types)
        } catch (_: ActivityNotFoundException) {
            model.error.value = R.string.import_no_picker
        } catch (_: SecurityException) {
            model.error.value = R.string.import_denied
        }
    }
}

@Composable
private fun LibraryFeedback(model: LibraryViewModel, snacks: SnackbarHostState) {
    val progress by model.importing.collectAsStateWithLifecycle()
    val result by model.report.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    progress?.let { ImportStatus(it, onCancel = model::cancelImport) }
    result?.let { report ->
        if (report.failures.isNotEmpty()) {
            ImportProblems(report) { model.report.value = null }
        } else {
            val message = if (report.restoring) stringResource(R.string.import_repaired)
            else stringResource(R.string.import_success, report.count)
            LaunchedEffect(report, message) {
                try {
                    snacks.showSnackbar(message)
                } finally {
                    model.report.compareAndSet(report, null)
                }
            }
        }
    }
    error?.let {
        val message = stringResource(it)
        LaunchedEffect(message) {
            snacks.showSnackbar(message)
            model.error.value = null
        }
    }
}
