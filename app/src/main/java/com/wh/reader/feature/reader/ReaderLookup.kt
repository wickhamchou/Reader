package com.wh.reader.feature.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.datasource.IndexedText
import com.wh.reader.data.datasource.SearchHit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun ReaderLookup(
    bookId: Long,
    document: IndexedText,
    search: Boolean,
    position: Long,
    transform: ReadingTextTransform,
    onJump: (Long, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val model = viewModel(key = "lookup-$bookId") {
        ReaderLookupViewModel(document, createSavedStateHandle())
    }
    if (!search) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            ChapterDrawer(model, document.charCount, position, transform, { onJump(it, null) }, onDismiss)
        }
        return
    }
    // Leave space for the results while the keyboard is open. The grip stays freely resizable.
    ReaderSheet(onDismiss, initialFraction = .75f) { closeThen ->
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            SearchPanel(
                model,
                transform,
                onJump = { target, term -> closeThen { onJump(target, term) } },
                onDismiss = { closeThen(onDismiss) },
            )
        }
    }
}

@Composable
private fun SearchPanel(
    model: ReaderLookupViewModel,
    transform: ReadingTextTransform,
    onJump: (Long, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val state by model.search.collectAsStateWithLifecycle()
    LifecycleStartEffect(model) {
        model.resumeSearch()
        onStopOrDispose { model.stopSearch() }
    }
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (state.query.isEmpty()) requester.requestFocus()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = state.query,
            onValueChange = model::editQuery,
            modifier = Modifier.weight(1f).focusRequester(requester),
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            label = { Text(stringResource(R.string.reader_lookup_search)) },
            placeholder = { Text(stringResource(R.string.reader_lookup_placeholder)) },
            trailingIcon = if (state.query.isNotEmpty()) {
                {
                    IconButton(onClick = hapticClick { model.editQuery("") }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.reader_lookup_clear))
                    }
                }
            } else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.close)) }
    }
    if (state.query.length == MAX_QUERY_LENGTH) {
        Text(
            stringResource(R.string.reader_lookup_limit, MAX_QUERY_LENGTH),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (state.term.isEmpty()) return
    if (state.failed) {
        LookupError(model::resumeSearch)
        return
    }
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
    val total = state.page?.total ?: 0L
    val summary = when {
        state.loading -> stringResource(R.string.reader_lookup_progress, total)
        total == 0L -> stringResource(R.string.reader_lookup_no_matches)
        else -> stringResource(R.string.reader_lookup_count, total)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = summary,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp, horizontal = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.offset > 0 || state.hasNext) {
            val chevron = painterResource(R.drawable.ic_chevron_right)
            IconButton(onClick = hapticClick { model.turnPage(false) }, enabled = state.offset > 0) {
                Icon(chevron, stringResource(R.string.reader_lookup_previous), Modifier.rotate(180f))
            }
            Text(
                stringResource(R.string.reader_lookup_page, state.offset / MATCHES_PER_PAGE + 1),
                style = MaterialTheme.typography.labelLarge,
            )
            IconButton(onClick = hapticClick { model.turnPage(true) }, enabled = state.hasNext) {
                Icon(chevron, stringResource(R.string.reader_lookup_next))
            }
        }
    }
    key(state.term, state.offset) {
        val list = rememberLazyListState()
        LazyColumn(
            modifier = Modifier.fillMaxWidth().readerScrollbar(list),
            state = list,
            contentPadding = PaddingValues(end = 16.dp, bottom = 16.dp),
        ) {
            itemsIndexed(state.page?.hits.orEmpty(), key = { _, hit -> hit.position }) { index, hit ->
                ListItem(
                    onClick = hapticClick { onJump(hit.position, state.term) },
                    leadingContent = {
                        Text(
                            text = (state.offset + index + 1L).toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                ) { MatchText(hit, transform) }
            }
        }
    }
}

@Composable
private fun MatchText(hit: SearchHit, transform: ReadingTextTransform) {
    val colors = MaterialTheme.colorScheme
    val annotated = remember(hit, colors, transform) {
        val display = transform.apply(hit.context)
        buildAnnotatedString {
            append(display.text)
            addStyle(
                SpanStyle(
                    color = colors.onTertiaryContainer,
                    background = colors.tertiaryContainer,
                    fontWeight = FontWeight.Bold,
                ),
                display.displayOffset(hit.highlightStart),
                display.displayOffset(hit.highlightEnd, end = true),
            )
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ChapterDrawer(
    model: ReaderLookupViewModel,
    charCount: Long,
    position: Long,
    transform: ReadingTextTransform,
    onJump: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val dismiss by rememberUpdatedState(onDismiss)
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(drawer) {
        // An overlay has no anchors until its first layout, including after a size change.
        snapshotFlow { drawer.currentOffset }.first { it.isFinite() }
        // Back can interrupt open() and cancel its job. Keep the dismissal observer
        // outside that job, otherwise a closed drawer can leave the touch shield behind.
        if (drawer.isClosed) launch { drawer.open() }.join()
        // Drag, scrim, predictive back and explicit actions all settle here.
        snapshotFlow {
            drawer.isClosed && !drawer.isAnimationRunning && drawer.targetValue == DrawerValue.Closed
        }.first { it }
        (afterClose ?: dismiss).invoke()
    }
    LaunchedEffect(afterClose) {
        if (afterClose != null) {
            snapshotFlow { drawer.isOpen }.first { it }
            drawer.close()
        }
    }
    // ModalDrawerSheet handles back once open. Guard the entrance animation as well.
    BackHandler(enabled = drawer.isClosed) { afterClose = dismiss }
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawer.isOpen && afterClose == null,
        drawerContent = {
            ModalDrawerSheet(
                drawerState = drawer,
                drawerShape = RectangleShape,
                windowInsets = WindowInsets.safeDrawing,
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(.86f),
            ) {
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    ChapterPanel(
                        model, charCount, position, transform,
                        onJump = { target -> afterClose = { onJump(target) } },
                        onDismiss = { afterClose = dismiss },
                    )
                }
            }
        },
    ) {
        // The scrim accepts taps only when fully open. Keep this overlay in the hit path
        // throughout the transition so touches cannot reach the underlying reader.
        Spacer(Modifier.fillMaxSize().pointerInput(Unit) {})
    }
}

@Composable
private fun ChapterPanel(
    model: ReaderLookupViewModel,
    charCount: Long,
    position: Long,
    transform: ReadingTextTransform,
    onJump: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(model) { model.loadChapters() }
    val result by model.chapters.collectAsStateWithLifecycle()
    val index = result?.getOrNull()
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing && index != null) {
        ChapterRuleDialog(model, index, transform, onDismissOutside = onDismiss) { editing = false }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.reader_lookup_chapters),
            modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        if (model.canEditChapters) {
            IconButton(onClick = hapticClick { editing = true }, enabled = index != null) {
                Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.reader_chapter_rule))
            }
        }
        TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.close)) }
    }
    val chapters = index?.entries
    when {
        result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        chapters == null -> LookupError(model::loadChapters)
        chapters.isEmpty() -> PercentJump(charCount, onJump)
        else -> key(index.rule) {
            val current = chapters.binarySearchBy(position) { it.position }
                .let { if (it < 0) -it - 2 else it }
            val list = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().readerScrollbar(list),
                state = list,
                contentPadding = PaddingValues(top = 8.dp, end = 16.dp, bottom = 8.dp),
            ) {
                itemsIndexed(chapters, key = { _, chapter -> chapter.position }) { index, chapter ->
                    ListItem(
                        selected = index == current,
                        onClick = hapticClick { onJump(chapter.position) },
                        trailingContent = {
                            Text(stringResource(R.string.reader_lookup_percent, chapter.position * 100.0 / charCount))
                        },
                    ) { Text(remember(chapter, transform) { transform.apply(chapter.title).text }) }
                }
            }
        }
    }
}

@Composable
private fun PercentJump(charCount: Long, onJump: (Long) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val percent = input.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
    val jump = {
        if (percent != null) onJump((percent / 100 * charCount).toLong().coerceAtMost(charCount - 1))
    }
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxWidth().readerScrollbar(scroll).verticalScroll(scroll)
            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.reader_lookup_no_chapters), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = input,
            onValueChange = { if (it.length <= 7) input = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = input.isNotEmpty() && percent == null,
            label = { Text(stringResource(R.string.reader_lookup_input)) },
            supportingText = { Text(stringResource(R.string.reader_lookup_range)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { jump() }),
        )
        Button(onClick = hapticClick(jump), enabled = percent != null, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.reader_lookup_jump))
        }
    }
}

@Composable
private fun LookupError(onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.reader_lookup_error),
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = hapticClick(onRetry)) { Text(stringResource(R.string.reader_lookup_retry)) }
    }
}
