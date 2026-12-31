package com.wh.reader.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick

@Composable
internal fun ShelfTabs(
    pages: List<ShelfPage>,
    active: Int,
    onSelect: (Int) -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
    canManage: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PrimaryScrollableTabRow(
            selectedTabIndex = active,
            modifier = Modifier.weight(1f),
            edgePadding = 0.dp,
            divider = {},
        ) {
            pages.forEachIndexed { index, page ->
                val selected = active == index
                Tab(
                    selected = selected,
                    onClick = if (selected) ({}) else hapticClick { onSelect(index) },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                if (index == 0) stringResource(R.string.shelf_all) else page.name,
                                modifier = Modifier.widthIn(max = 160.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val colors = MaterialTheme.colorScheme
                            Badge(
                                containerColor = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            ) { Text(stringResource(R.string.shelf_count, page.books.size)) }
                        }
                    },
                )
            }
        }
        if (canManage && active > 0) {
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = hapticClick { open = true }) {
                    Icon(painterResource(R.drawable.ic_book_more), stringResource(R.string.shelf_manage))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shelf_rename)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_edit), null) },
                        onClick = hapticClick { open = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shelf_delete)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null) },
                        onClick = hapticClick { open = false; onRemove() },
                    )
                }
            }
        }
    }
}

/** A new shelf can be created with the current selection in the same transaction. */
@Composable
internal fun EditShelves(
    pages: List<ShelfPage>,
    rename: ShelfPage?,
    ids: Set<Long>,
    onSave: (Map<Long, Boolean>, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val assigning = ids.isNotEmpty()
    val existing = rename?.name.orEmpty()
    val input = rememberTextFieldState(existing, TextRange(0, existing.length))
    var editing by rememberSaveable { mutableStateOf(!assigning || pages.size == 1) }
    val name = if (editing) input.text.toString().trim() else ""
    val duplicate = name.isNotEmpty() && (
        name == stringResource(R.string.shelf_all) ||
            pages.any { it.id != rename?.id && name.equals(it.name, ignoreCase = true) }
        )
    var changes by rememberSaveable { mutableStateOf(mapOf<Long, Boolean>()) }
    val enabled = !duplicate && if (editing) name.isNotEmpty() && name != existing else changes.isNotEmpty()
    val save = { if (enabled) onSave(changes, name.takeIf { editing }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            val label = when {
                rename != null -> R.string.shelf_rename
                !assigning -> R.string.shelf_create
                pages.size == 1 -> R.string.shelf_assign_new
                else -> R.string.shelf_assign
            }
            Text(stringResource(label))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (assigning) {
                    pages.drop(1).forEach { page ->
                        val initial = remember(ids, page.books) {
                            when (page.books.count { it.id in ids }) {
                                0 -> ToggleableState.Off
                                ids.size -> ToggleableState.On
                                else -> ToggleableState.Indeterminate
                            }
                        }
                        val state = changes[page.id]?.let { ToggleableState(it) } ?: initial
                        val toggle = hapticClick {
                            val next = when (state) {
                                ToggleableState.On -> ToggleableState.Off
                                ToggleableState.Off -> if (initial == ToggleableState.Indeterminate) initial else ToggleableState.On
                                ToggleableState.Indeterminate -> ToggleableState.On
                            }
                            changes = if (next == initial) changes - page.id
                            else changes + (page.id to (next == ToggleableState.On))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .triStateToggleable(state, role = Role.Checkbox, onClick = toggle),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            TriStateCheckbox(state, onClick = null)
                            Text(page.name)
                        }
                    }
                }
                if (editing) {
                    val focus = remember { FocusRequester() }
                    OutlinedTextField(
                        state = input,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus),
                        label = { Text(stringResource(R.string.shelf_name)) },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        onKeyboardAction = { save() },
                        isError = duplicate,
                        supportingText = { if (duplicate) Text(stringResource(R.string.shelf_duplicate)) },
                    )
                    LaunchedEffect(focus) { focus.requestFocus() }
                } else {
                    TextButton(onClick = hapticClick { editing = true }) {
                        Text(stringResource(R.string.shelf_assign_new))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = hapticClick(save), enabled = enabled) { Text(stringResource(R.string.book_dialog_save)) }
        },
        dismissButton = { TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) } },
    )
}

@Composable
internal fun DeleteShelf(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shelf_delete)) },
        text = {
            Text(stringResource(R.string.shelf_delete_message, name), Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton(onClick = hapticClick(onConfirm)) {
                Text(stringResource(R.string.shelf_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) } },
    )
}
