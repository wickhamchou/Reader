package com.wh.reader.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick

private val encodings = listOf(null, "UTF-8", "GB18030", "UTF-16LE", "UTF-16BE")

@Composable
fun ImportOptions(onChoose: (String?) -> Unit, onDismiss: () -> Unit) {
    var encoding by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_options_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.import_options_description))
                Text(
                    stringResource(R.string.import_formats),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                EncodingField(encoding, onSelect = { encoding = it })
            }
        },
        confirmButton = {
            Button(onClick = hapticClick { onChoose(encoding) }) {
                Icon(painterResource(R.drawable.ic_folder_open), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.import_choose_files))
            }
        },
        dismissButton = {
            TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.book_dialog_cancel)) }
        },
    )
}

@Composable
private fun EncodingField(encoding: String?, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val auto = stringResource(R.string.import_encoding_auto)
    val openMenu = hapticClick { expanded = true }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (it) openMenu() else expanded = false },
    ) {
        OutlinedTextField(
            value = encoding ?: auto,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            label = { Text(stringResource(R.string.import_encoding_label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            encodings.forEach { option ->
                DropdownMenuItem(
                    modifier = Modifier.semantics { selected = option == encoding },
                    text = {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(option ?: auto)
                            if (option == "GB18030") {
                                Text(
                                    stringResource(R.string.import_encoding_gbk),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    onClick = hapticClick {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
fun ImportStatus(progress: ImportProgress, onCancel: () -> Unit) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.import_step, progress.number, progress.total),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMedium,
                )
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (progress.name.isNotBlank()) {
                    Text(
                        progress.name,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = hapticClick(onCancel), modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.import_cancel))
                }
            }
        }
    }
}

@Composable
fun ImportProblems(report: ImportReport, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (report.restoring) R.string.import_restore_failed else R.string.import_result))
        },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    Text(stringResource(R.string.import_counts, report.count, report.failures.size))
                }
                items(report.failures) { failure ->
                    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                        Text(
                            text = failure.name.ifBlank { stringResource(R.string.import_unknown_file) },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(stringResource(failure.reason), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = hapticClick(onDismiss)) { Text(stringResource(R.string.close)) }
        },
    )
}
