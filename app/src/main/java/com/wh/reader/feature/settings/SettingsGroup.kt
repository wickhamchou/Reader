package com.wh.reader.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.core.ui.hapticToggle

internal data class Setting(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val summary: String? = null,
    val checked: Boolean? = null,
    val action: (() -> Unit)? = null,
)

@Composable
internal fun SettingsGroup(@StringRes label: Int, vararg items: Setting?) {
    Text(
        text = stringResource(label),
        modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
    val rows = items.filterNotNull()
    val colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        rows.forEachIndexed { index, item ->
            val shapes = ListItemDefaults.segmentedShapes(index, rows.size)
            val icon = @Composable {
                Icon(painterResource(item.icon), null, tint = MaterialTheme.colorScheme.primary)
            }
            val detail: (@Composable () -> Unit)? = item.summary?.let { { Text(it) } }
            val title = @Composable { Text(stringResource(item.title)) }
            when {
                item.action == null -> SegmentedListItem(
                    shapes = shapes, colors = colors, leadingContent = icon, supportingContent = detail,
                ) { title() }
                item.checked != null -> SegmentedListItem(
                    checked = item.checked, onCheckedChange = hapticToggle { item.action() },
                    shapes = shapes.copy(selectedShape = shapes.shape), colors = colors,
                    leadingContent = icon, supportingContent = detail,
                    trailingContent = { Switch(checked = item.checked, onCheckedChange = null) },
                ) { title() }
                else -> SegmentedListItem(
                    onClick = hapticClick(item.action), shapes = shapes, colors = colors,
                    leadingContent = icon, supportingContent = detail,
                    trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
                ) { title() }
            }
        }
    }
}

@Composable
internal fun <T> ChoiceDialog(
    @StringRes title: Int,
    items: List<T>,
    selected: T,
    label: (T) -> Int,
    onDismiss: () -> Unit,
    sample: (@Composable (T) -> Unit)? = null,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                items.forEach { item ->
                    val select = hapticClick {
                        onSelect(item)
                        onDismiss()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .selectable(item == selected, role = Role.RadioButton, onClick = select)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        RadioButton(selected = item == selected, onClick = null)
                        Text(stringResource(label(item)), Modifier.weight(1f))
                        sample?.invoke(item)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) }
        },
    )
}
