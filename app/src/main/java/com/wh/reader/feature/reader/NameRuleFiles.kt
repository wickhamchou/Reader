package com.wh.reader.feature.reader

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.PopupProperties
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick
import com.wh.reader.data.datasource.MAX_NAME_RULES
import com.wh.reader.data.datasource.NameRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun NameRuleFileMenu(
    rules: List<NameRule>?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onImport: (List<NameRule>) -> Unit,
    onError: (String) -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(rules)
    val applyImport by rememberUpdatedState(onImport)
    val report by rememberUpdatedState(onError)
    // Launchers must remain registered after the menu closes to receive the document URI.
    val importFile = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val draft = rules
        if (uri != null && draft != null) scope.launch {
            busy = true
            val merged = try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openInputStream(uri)).use { importRuleFile(it, draft) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = (e as? RuleFileProblem)?.messageId ?: R.string.rule_file_import_failed
                report(resources.getString(message, MAX_NAME_RULES))
                return@launch
            } finally {
                busy = false
            }
            if (draft == current) applyImport(merged) else report(resources.getString(R.string.rule_file_changed))
        }
    }
    val exportFile = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val draft = rules
        if (uri != null && !draft.isNullOrEmpty()) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val bytes = encodeRuleFile(draft)
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                report(resources.getString(R.string.rule_file_export_failed))
            } finally {
                busy = false
            }
        }
    }
    fun pick(launch: () -> Unit) {
        onExpandedChange(false)
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            report(resources.getString(R.string.rule_file_picker_failed))
        } catch (_: SecurityException) {
            report(resources.getString(R.string.rule_file_picker_failed))
        }
    }
    BackHandler(enabled = expanded) { onExpandedChange(false) }
    Box {
        IconButton(onClick = hapticClick { onExpandedChange(true) }, enabled = !busy) {
            Icon(painterResource(R.drawable.ic_book_more), stringResource(R.string.rule_file_actions))
        }
        // The dialog distinguishes touches inside its card from touches on the book.
        DropdownMenuPopup(
            expanded = expanded, onDismissRequest = { onExpandedChange(false) },
            properties = PopupProperties(focusable = false, dismissOnClickOutside = false),
        ) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                DropdownMenuItem(
                    onClick = hapticClick { pick { importFile.launch(arrayOf("*/*")) } },
                    enabled = rules != null,
                    shape = MenuDefaults.leadingItemShape,
                    leadingIcon = { Icon(painterResource(R.drawable.ic_folder_open), null) },
                    text = { Text(stringResource(R.string.rule_file_import)) },
                )
                DropdownMenuItem(
                    onClick = hapticClick { pick { exportFile.launch(resources.getString(R.string.rule_file_name)) } },
                    enabled = !rules.isNullOrEmpty(),
                    shape = MenuDefaults.middleItemShape,
                    leadingIcon = { Icon(painterResource(R.drawable.ic_rule_export), null) },
                    text = { Text(stringResource(R.string.rule_file_export)) },
                )
                val canClear = rules == null || rules.isNotEmpty()
                DropdownMenuItem(
                    onClick = hapticClick { onExpandedChange(false); onClear() },
                    enabled = canClear,
                    shape = MenuDefaults.trailingItemShape,
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_delete), null,
                            tint = MaterialTheme.colorScheme.error.copy(alpha = if (canClear) 1f else .38f),
                        )
                    },
                    text = { Text(stringResource(R.string.rule_file_clear)) },
                )
            }
        }
    }
}
