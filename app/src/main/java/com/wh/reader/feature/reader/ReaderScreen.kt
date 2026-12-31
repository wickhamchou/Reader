package com.wh.reader.feature.reader

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wh.reader.R
import com.wh.reader.ReaderApplication
import com.wh.reader.core.designsystem.ReaderPaperTheme
import com.wh.reader.core.designsystem.ReadingPaper

@Composable
internal fun ReaderScreen(bookId: Long, defaults: ReadingDefaultsViewModel, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as ReaderApplication
    val model = viewModel { ReaderViewModel(bookId, app.library, app.appScope) }
    val style by defaults.style.collectAsStateWithLifecycle()
    val page by model.page.collectAsStateWithLifecycle()
    val failed by model.unavailable.collectAsStateWithLifecycle()
    var controls by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<ReaderPanel?>(null) }
    LifecycleResumeEffect(model) {
        model.resume()
        onPauseOrDispose { model.pause() }
    }
    val darkSlot = style.darkSlot(isSystemInDarkTheme())
    val paper = style.paper(darkSlot)
    ReaderPaperTheme(paper) { colors ->
        val showTools = controls || failed || panel != null
        val barBackground = if (showTools) MaterialTheme.colorScheme.surfaceContainer else colors.background
        ReaderSystemBars(
            showStatusBar = showTools || style.showStatusBar,
            showNavigationBar = showTools || style.showNavigationBar,
            lightBackground = barBackground.luminance() >= .18f,
        )
        Surface(Modifier.fillMaxSize(), color = if (failed) MaterialTheme.colorScheme.surface else colors.background) {
            val bars = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val active = page
                when {
                    failed -> Unavailable(model::open, onBack)
                    active == null -> CircularProgressIndicator()
                    else -> {
                        PaperImage(paper)
                        ReaderText(
                            active, style, colors.foreground, model, onToggle = { controls = !controls },
                            modifier = Modifier.fillMaxSize(),
                        )
                        ReaderControls(
                            active.book.title, active.book.document.charCount, model,
                            controls && panel == null, onBack, onPanel = { panel = it },
                        ) { preview ->
                            ReaderStyleContent(style, defaults, preview, onChapters = { panel = ReaderPanel.Chapters }) {
                                controls = false
                            }
                        }
                        when (panel) {
                            ReaderPanel.Style -> ReaderStyleSheet(style, defaults) { panel = null }
                            ReaderPanel.Chapters, ReaderPanel.Search -> ReaderLookup(
                                bookId, active.book.document, panel == ReaderPanel.Search,
                                model.position.collectAsStateWithLifecycle().value,
                                onJump = { position, term ->
                                    panel = null
                                    controls = false
                                    model.jump(position, term)
                                },
                                onDismiss = {
                                    if (panel == ReaderPanel.Chapters) controls = false
                                    panel = null
                                },
                            )
                            null -> Unit
                        }
                    }
                }
                val snacks = remember { SnackbarHostState() }
                SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bars))
                val saveFailed by model.saveFailed.collectAsStateWithLifecycle()
                if (saveFailed) {
                    val warning = stringResource(R.string.reader_save_failed)
                    LaunchedEffect(warning) {
                        snacks.showSnackbar(warning)
                        model.saveFailed.value = false
                    }
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.PaperImage(paper: ReadingPaper) {
    if (paper.useImage && paper.image != null) {
        Image(
            bitmap = paper.image.bitmap,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            alpha = 1f - paper.imageTransparency / 100f,
        )
    }
}

@Composable
private fun Unavailable(retry: () -> Unit, back: () -> Unit) {
    Column(
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing).widthIn(max = 480.dp)
            .verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.reader_missing), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.reader_restore_hint))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = retry) { Text(stringResource(R.string.library_retry)) }
            Button(onClick = back) { Text(stringResource(R.string.reader_back)) }
        }
    }
}

@Composable
private fun ReaderSystemBars(showStatusBar: Boolean, showNavigationBar: Boolean, lightBackground: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    val statusBars = WindowInsetsCompat.Type.statusBars()
    val navigationBars = WindowInsetsCompat.Type.navigationBars()
    DisposableEffect(controller) {
        val status = controller.isAppearanceLightStatusBars
        val navigation = controller.isAppearanceLightNavigationBars
        val behavior = controller.systemBarsBehavior
        val navigationContrast = window.isNavigationBarContrastEnforced
        // Keep the final line visible behind three-button navigation, just like gesture navigation.
        window.isNavigationBarContrastEnforced = false
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller.show(statusBars or navigationBars)
            window.isNavigationBarContrastEnforced = navigationContrast
            controller.systemBarsBehavior = behavior
            controller.isAppearanceLightStatusBars = status
            controller.isAppearanceLightNavigationBars = navigation
        }
    }
    LifecycleResumeEffect(showStatusBar, showNavigationBar, lightBackground, controller) {
        controller.isAppearanceLightStatusBars = lightBackground
        controller.isAppearanceLightNavigationBars = lightBackground
        if (showStatusBar) controller.show(statusBars) else controller.hide(statusBars)
        if (showNavigationBar) controller.show(navigationBars) else controller.hide(navigationBars)
        onPauseOrDispose {}
    }
}
