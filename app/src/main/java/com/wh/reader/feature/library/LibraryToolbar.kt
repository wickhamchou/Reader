package com.wh.reader.feature.library

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.PageHeader
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.repository.ShelfSort

@Composable
internal fun LibraryToolbar(
    count: Int,
    grid: Boolean,
    order: ShelfSort,
    onSearch: () -> Unit,
    onLayout: () -> Unit,
    onSort: (ShelfSort) -> Unit,
    onNewShelf: () -> Unit,
    showTabs: Boolean,
) {
    BoxWithConstraints {
        val showCount = !showTabs && (count == 0 || maxWidth > 196.dp + 133.dp * LocalDensity.current.fontScale)
        PageHeader(
            title = R.string.library,
            actions = {
                if (count > 0) {
                    Tool(R.drawable.ic_search, R.string.library_search, onSearch)
                    if (grid) Tool(R.drawable.ic_view_list, R.string.library_list, onLayout)
                    else Tool(R.drawable.ic_grid_view, R.string.library_grid, onLayout)
                    SortMenu(order, onSort)
                }
                Tool(R.drawable.ic_shelf_add, R.string.shelf_create, onNewShelf)
            },
        ) {
            if (showCount) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = CircleShape) {
                    Text(
                        text = stringResource(R.string.library_count, count),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SortMenu(order: ShelfSort, onSort: (ShelfSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Tool(R.drawable.ic_sort, R.string.library_sort) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ShelfSort.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(stringResource(choice.label)) },
                    modifier = Modifier.semantics { selected = order == choice },
                    trailingIcon = {
                        if (order == choice) Icon(painterResource(R.drawable.ic_book_check), null)
                    },
                    onClick = hapticClick {
                        expanded = false
                        onSort(choice)
                    },
                )
            }
        }
    }
}

@Composable
internal fun SearchToolbar(
    query: String,
    requestFocus: Boolean,
    onFocused: () -> Unit,
    onChange: (String?) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .focusRequester(focus),
        placeholder = { Text(stringResource(R.string.library_search)) },
        leadingIcon = { Tool(R.drawable.ic_arrow_back, R.string.library_close_search) { onChange(null) } },
        trailingIcon = {
            if (query.isNotEmpty()) Tool(R.drawable.ic_close, R.string.library_clear_search) { onChange("") }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { manager.clearFocus() }),
    )
    if (requestFocus) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            onFocused()
        }
    }
}

@Composable
internal fun SelectionToolbar(
    count: Int,
    allSelected: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onAssign: () -> Unit,
    onRemove: () -> Unit,
) {
    TopAppBar(
        title = {
            Text(stringResource(R.string.library_selected, count), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = { Tool(R.drawable.ic_close, R.string.library_exit_selection, onClose) },
        actions = {
            val label = if (allSelected) R.string.library_deselect_all else R.string.library_select_all
            Tool(R.drawable.ic_select_all, label, onSelectAll)
            Tool(R.drawable.ic_shelves, R.string.shelf_assign, onAssign)
            Tool(R.drawable.ic_delete, R.string.book_remove, onRemove)
        },
    )
}

@Composable
private fun Tool(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    IconButton(onClick = hapticClick(onClick)) { Icon(painterResource(icon), stringResource(label)) }
}
