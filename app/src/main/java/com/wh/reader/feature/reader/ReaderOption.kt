package com.wh.reader.feature.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.wh.reader.core.ui.hapticToggle

/** Clip the ends of the stack, so optional rows can appear without tracking their indices. */
@Composable
internal fun ReaderOptionGroup(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) { content() }
}

@Composable
internal fun ReaderOption(
    @StringRes title: Int? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ListItemDefaults.shapes().shape,
        color = if (colors.surface.luminance() > .5f) colors.surfaceContainerLowest else colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (title != null) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            }
            content()
        }
    }
}

@Composable
internal fun ReaderSwitch(
    @StringRes label: Int,
    checked: Boolean,
    @StringRes supportingText: Int? = null,
    onChange: (Boolean) -> Unit,
) {
    ReaderOption {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(checked, role = Role.Switch, onValueChange = hapticToggle(onChange)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                if (supportingText != null) {
                    Text(
                        stringResource(supportingText),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

/** The slider announces its own label and value; don't duplicate them for TalkBack. */
@Composable
internal fun SliderLabel(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}
