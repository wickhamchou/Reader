package com.wh.reader.feature.reader

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.core.ui.hapticToggle
import com.wh.reader.data.datasource.MAX_NAME_RULES
import com.wh.reader.data.datasource.NameRule

@Composable
internal fun NameReplacementDialog(
    bookRules: List<NameRule>,
    sharedRules: List<NameRule>,
    selectedName: String?,
    onSave: (List<NameRule>, List<NameRule>) -> Unit,
    onDismiss: () -> Unit,
) {
    val book = rememberSaveable(saver = NameRuleDrafts.Saver) { NameRuleDrafts.create(bookRules, selectedName) }
    val shared = rememberSaveable(saver = NameRuleDrafts.Saver) { NameRuleDrafts.create(sharedRules) }
    var global by rememberSaveable { mutableStateOf(false) }
    var fileMenuOpen by remember { mutableStateOf(false) }
    val drafts = if (global) shared else book
    val other = if (global) book else shared
    val selectedIndex = remember {
        book.rows.indexOfFirst { !it.regex && it.from == selectedName }.coerceAtLeast(0)
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val query = filter.orEmpty().trim()
    val rows = drafts.rows
    // Keep an edited search result in the list even if its new name no longer matches.
    val matches = remember(global, query, rows.map { it.id }) {
        rows.filter { it.from.contains(query, true) || it.to.contains(query, true) }.map { it.id }.toSet()
    }
    fun reset(index: Int = 0) {
        message = null
        filter = null
        list.requestScrollToItem(index)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val colors = MaterialTheme.colorScheme
        Box(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 8.dp)
                .widthIn(max = 560.dp).heightIn(max = 680.dp).fillMaxWidth(),
        ) {
            Surface(color = colors.surfaceContainerHigh, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_name_replace), null, tint = colors.primary)
                        Text(
                            stringResource(R.string.reader_name_replace), Modifier.padding(start = 12.dp).weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (rows.size >= 5 || filter != null) {
                            IconButton(onClick = hapticClick { if (filter == null) filter = "" else reset() }) {
                                if (filter == null) Icon(painterResource(R.drawable.ic_search), stringResource(R.string.name_rule_filter))
                                else Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                            }
                        }
                        key(global) {
                            NameRuleFileMenu(
                                rules = drafts.rules,
                                expanded = fileMenuOpen,
                                onExpandedChange = { fileMenuOpen = it },
                                onImport = { drafts.replaceAll(it); reset() },
                                onError = { message = it },
                                onClear = { drafts.replaceAll(emptyList()); reset() },
                            )
                        }
                    }
                    ChoiceGroup(listOf(false, true), global, onSelect = {
                        reset(drafts.transferSelectionTo(other))
                        global = it
                    }) {
                        Text(stringResource(if (it) R.string.name_rule_global else R.string.name_rule_book))
                    }
                    filter?.let {
                        OutlinedTextField(
                            value = it, onValueChange = { value -> filter = value; list.requestScrollToItem(0) },
                            label = { Text(stringResource(R.string.name_rule_filter)) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.large,
                        )
                    }
                    val error = when {
                        drafts.overLimit -> stringResource(R.string.name_rule_full)
                        other.rules == null -> stringResource(
                            R.string.name_rule_check,
                            stringResource(if (global) R.string.name_rule_book else R.string.name_rule_global),
                        )
                        else -> message
                    }
                    Text(
                        error ?: stringResource(R.string.name_rule_hint),
                        Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                        color = if (error == null) colors.onSurfaceVariant else colors.error,
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                        state = list, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (matches.isEmpty()) {
                            item { Text(stringResource(R.string.name_rule_no_match), Modifier.padding(16.dp)) }
                        }
                        items(rows.filter { it.id in matches }, key = { "$global:${it.id}" }) { row ->
                            NameRuleEditor(
                                row, drafts.errors[row.id],
                                onEdit = { edited ->
                                    message = null
                                    val index = rows.indexOfFirst { it.id == edited.id }
                                    if (index >= 0) rows[index] = edited.copy(prefilled = false)
                                },
                                onRemove = {
                                    message = null
                                    drafts.remove(row)
                                },
                                canRemove = rows.size > 1 || !row.empty || row.regex || !row.enabled,
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            enabled = rows.size < MAX_NAME_RULES || rows.any { it.empty },
                            onClick = hapticClick { reset(drafts.addBlank()) },
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp))
                            Text(stringResource(R.string.name_rule_add), Modifier.padding(start = 4.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) }
                        Button(
                            enabled = book.rules != null && shared.rules != null,
                            onClick = hapticClick {
                                onSave(book.rules ?: return@hapticClick, shared.rules ?: return@hapticClick)
                                onDismiss()
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(stringResource(R.string.book_dialog_save)) }
                    }
                }
            }
            // Dismiss the menu without letting the same tap edit, delete or save a rule.
            if (fileMenuOpen) {
                Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { fileMenuOpen = false } })
            }
        }
    }
}

@Composable
private fun NameRuleEditor(
    row: NameDraft, error: Int?, onEdit: (NameDraft) -> Unit, onRemove: () -> Unit, canRemove: Boolean,
) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    row.from, { if (it.length <= maxOf(row.from.length, 128)) onEdit(row.copy(from = it)) },
                    Modifier.weight(1f), singleLine = true,
                    label = { Text(stringResource(R.string.name_rule_from)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    shape = MaterialTheme.shapes.medium,
                    isError = error != null,
                )
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                OutlinedTextField(
                    row.to, { if (it.length <= 128) onEdit(row.copy(to = it)) },
                    Modifier.weight(1f), singleLine = true,
                    label = { Text(stringResource(R.string.name_rule_to)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    shape = MaterialTheme.shapes.medium,
                )
                IconButton(onClick = hapticClick(onRemove), enabled = canRemove, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_delete), stringResource(R.string.name_rule_remove),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (error != null) {
                Text(stringResource(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(Modifier.fillMaxWidth()) {
                RuleOption(stringResource(R.string.name_rule_apply), row.enabled) { onEdit(row.copy(enabled = it)) }
                RuleOption(stringResource(R.string.name_rule_regex), row.regex) { onEdit(row.copy(regex = it)) }
            }
        }
    }
}

@Composable
private fun RuleOption(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.clip(MaterialTheme.shapes.medium)
            .toggleable(checked, role = Role.Checkbox, onValueChange = hapticToggle(onChange))
            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
