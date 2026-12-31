package com.wh.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.wh.reader.R
import com.wh.reader.core.designsystem.ReaderPaperTheme
import com.wh.reader.core.designsystem.ReadingStyle

/** The settings scaffold and navigation stay underneath this independent, full-window preview. */
@Composable
internal fun ReadingStylePreview(
    style: ReadingStyle,
    defaults: ReadingDefaultsViewModel,
    initialTab: Int,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val paper = style.paper(style.darkSlot(isSystemInDarkTheme()))
        ReaderPaperTheme(paper) { colors ->
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            val light = colors.background.luminance() >= .18f
            DisposableEffect(window, light) {
                if (window != null) {
                    window.isNavigationBarContrastEnforced = false
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    bars.isAppearanceLightStatusBars = light
                    bars.isAppearanceLightNavigationBars = light
                    bars.show(WindowInsetsCompat.Type.systemBars())
                }
                onDispose {}
            }
            Box(Modifier.fillMaxSize().background(colors.background)) {
                PaperImage(paper)
                val sample = stringResource(R.string.reading_preview_word)
                val paragraphs = remember(sample) { listOf(sample.repeat(150), sample.repeat(114)) }
                val textStyle = style.bodyStyle().indented(style)
                val label = stringResource(R.string.reading_preview)
                Column(
                    modifier = Modifier.fillMaxSize()
                        .clickable(interactionSource = null, indication = null, onClick = onDismiss)
                        .readingMargins(style)
                        .testTag("reading-preview")
                        .clearAndSetSemantics { contentDescription = label }
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(style.paragraphSpacing.dp),
                ) {
                    paragraphs.forEach { text ->
                        Text(text, Modifier.fillMaxWidth(), color = colors.foreground, style = textStyle)
                    }
                }
                val preview = remember { LayoutPreview(idleAlpha = .84f) }
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).imePadding().previewPanel(preview),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    ResizableReaderPanel {
                        ReaderStyleContent(style, defaults, preview, initialTab = initialTab, onDismiss = onDismiss)
                    }
                }
            }
        }
    }
}
