package com.wh.reader.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.datasource.ChapterRule
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ChapterRuleDialog(
    model: ReaderLookupViewModel,
    current: ChapterIndex,
    transform: ReadingTextTransform,
    onDismissOutside: () -> Unit,
    onDismiss: () -> Unit,
) {
    val saved = current.rule
    var custom by rememberSaveable { mutableStateOf(saved != null) }
    var expression by rememberSaveable { mutableStateOf(saved?.expression ?: "^第.{1,10}[章回卷节節话話集]") }
    var length by rememberSaveable { mutableStateOf((saved?.maxLength ?: 80).toString()) }
    var endings by rememberSaveable { mutableStateOf(saved?.excludedEndings ?: ChapterRule.DEFAULT_ENDINGS) }
    val max = length.toIntOrNull() ?: 0
    val rule = remember(custom, expression, max, endings) {
        if (!custom) null else try {
            ChapterRule(expression, max, endings)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    val valid = !custom || rule != null
    var preview by remember(valid, rule) {
        mutableStateOf(current.takeIf { valid && it.rule == rule })
    }
    var failed by remember(valid, rule) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(valid, rule) {
        if (!valid || preview != null) return@LaunchedEffect
        delay(350)
        try {
            preview = model.previewChapters(rule)
        } catch (_: IOException) {
            failed = true
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismissOutside() },
        title = { Text(stringResource(R.string.reader_chapter_rule)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    Modifier.selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (choice in listOf(false, true)) {
                        val label = if (choice) R.string.reader_chapter_custom else R.string.reader_chapter_auto
                        Row(
                            modifier = Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.large)
                                .selectable(custom == choice, !saving, Role.RadioButton, onClick = hapticClick { custom = choice })
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = custom == choice, onClick = null, enabled = !saving)
                            Text(stringResource(label))
                        }
                    }
                }
                if (custom) {
                    val invalidLength = max !in 1..ChapterRule.MAX_LENGTH
                    val invalidPattern = !invalidLength && rule == null
                    OutlinedTextField(
                        value = expression,
                        onValueChange = { if (it.length <= ChapterRule.MAX_EXPRESSION) expression = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        label = { Text(stringResource(R.string.reader_chapter_expression)) },
                        isError = invalidPattern,
                        supportingText = {
                            Text(stringResource(if (invalidPattern) R.string.reader_chapter_invalid else R.string.reader_chapter_hint))
                        },
                    )
                    OutlinedTextField(
                        value = length,
                        onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) length = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.reader_chapter_length)) },
                        isError = invalidLength,
                        supportingText = if (invalidLength) {
                            { Text(stringResource(R.string.reader_chapter_range, ChapterRule.MAX_LENGTH)) }
                        } else null,
                    )
                    OutlinedTextField(
                        value = endings,
                        onValueChange = { if (it.length <= ChapterRule.MAX_ENDINGS) endings = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        label = { Text(stringResource(R.string.reader_chapter_endings)) },
                    )
                } else {
                    Text(stringResource(R.string.reader_chapter_auto_hint))
                }
                if (failed) {
                    Text(
                        stringResource(if (preview == null) R.string.reader_lookup_error else R.string.reader_chapter_save_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (valid && preview == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                preview?.entries?.let { entries ->
                    Text(
                        stringResource(R.string.reader_chapter_preview, entries.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    for (chapter in entries.take(3)) {
                        Text(
                            remember(chapter, transform) { transform.apply(chapter.title).text },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && preview != null && (!custom || !preview?.entries.isNullOrEmpty()),
                onClick = hapticClick {
                    val result = preview ?: return@hapticClick
                    if (saving) return@hapticClick
                    saving = true
                    scope.launch {
                        try {
                            if (result.rule != current.rule) model.applyChapters(result)
                            onDismiss()
                        } catch (_: IOException) {
                            saving = false
                            failed = true
                        }
                    }
                },
            ) { Text(stringResource(R.string.reader_chapter_apply)) }
        },
        dismissButton = {
            TextButton(onClick = hapticClick(onDismiss), enabled = !saving) { Text(stringResource(R.string.book_dialog_cancel)) }
        },
    )
}
