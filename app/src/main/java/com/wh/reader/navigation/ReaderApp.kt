package com.wh.reader.navigation

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.wh.reader.R
import com.wh.reader.ReaderApplication
import com.wh.reader.data.repository.AppPreferences
import com.wh.reader.feature.history.HistoryScreen
import com.wh.reader.feature.library.LibraryScreen
import com.wh.reader.feature.reader.ReaderScreen
import com.wh.reader.feature.reader.ReadingDefaultsViewModel
import com.wh.reader.feature.settings.SettingsScreen

@Composable
fun ReaderApp(app: ReaderApplication) = SharedTransitionLayout {
    val readingDefaults = viewModel { ReadingDefaultsViewModel(app.reading) }
    val root = rememberNavController()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val movement = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    NavHost(
        navController = root,
        startDestination = "main",
        enterTransition = { fadeIn(effects) },
        exitTransition = { fadeOut(effects) },
    ) {
        composable("main") { main ->
            // Draw above the reader while sliding, independently of the pages' crossfade.
            val barModifier = Modifier
                .renderInSharedTransitionScopeOverlay { transition.currentState != transition.targetState }
                .animateEnterExit(
                    enter = slideInVertically(tween(420)) { it },
                    exit = slideOutVertically(tween(380)) { it },
                )
            MainTabs(app.settings, readingDefaults, barModifier) { bookId ->
                if (root.currentBackStackEntry == main) {
                    root.navigate("reader/$bookId") { launchSingleTop = true }
                }
            }
        }
        composable(
            route = "reader/{bookId}",
            arguments = listOf(navArgument("bookId") { type = NavType.LongType }),
            enterTransition = { fadeIn(effects) + slideInVertically(movement) { it / 32 } },
            popExitTransition = { fadeOut(effects) + slideOutVertically(movement) { it / 32 } },
        ) { entry ->
            val bookId = checkNotNull(entry.arguments).getLong("bookId")
            val bookStyle = viewModel { ReadingDefaultsViewModel(app.reading, bookId) }
            val ready by bookStyle.ready.collectAsStateWithLifecycle()
            if (ready) {
                ReaderScreen(bookId, bookStyle) {
                    if (root.currentBackStackEntry == entry) root.popBackStack()
                }
            } else {
                Surface {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
        }
    }
}

@Composable
private fun MainTabs(
    settings: AppPreferences,
    defaults: ReadingDefaultsViewModel,
    modifier: Modifier,
    onRead: (Long) -> Unit,
) {
    val controller = rememberNavController()
    val entry by controller.currentBackStackEntryAsState()
    val currentRoute = entry?.destination?.route ?: Tab.Library.route
    val window = LocalActivity.current?.window
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    LifecycleResumeEffect(light, window) {
        if (window != null) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
        onPauseOrDispose {}
    }
    val snacks = remember { SnackbarHostState() }
    val failed by settings.failed.collectAsStateWithLifecycle()
    if (failed) {
        val message = stringResource(R.string.settings_failed)
        LaunchedEffect(message) {
            snacks.showSnackbar(message)
            settings.failed.value = false
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snacks) },
        bottomBar = {
            ReaderNavigationBar(
                currentRoute = currentRoute,
                onSelect = controller::select,
                modifier = modifier,
            )
        },
    ) { padding ->
        NavHost(
            navController = controller,
            startDestination = Tab.Library.route,
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            enterTransition = {
                slideIntoContainer(tabDirection(), tabMotion) { it / 10 } +
                    fadeIn(tween(180, delayMillis = 60, easing = LinearEasing))
            },
            exitTransition = {
                slideOutOfContainer(tabDirection(), tabMotion) { it / 10 } +
                    fadeOut(tween(130, easing = LinearEasing))
            },
        ) {
            composable(Tab.Library.route) { LibraryScreen(onRead) }
            composable(Tab.History.route) {
                HistoryScreen(onRead, onReturnToLibrary = { controller.select(Tab.Library) })
            }
            composable(Tab.Settings.route) {
                SettingsScreen(defaults, onManageBooks = { controller.select(Tab.Library) })
            }
        }
    }
}

private val tabMotion = tween<IntOffset>(360, easing = CubicBezierEasing(.2f, 0f, 0f, 1f))

private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabDirection(): SlideDirection {
    // Restoring a saved tab can pop the stack even when moving to the next tab.
    val from = Tab.entries.indexOfFirst { it.route == initialState.destination.route }
    val to = Tab.entries.indexOfFirst { it.route == targetState.destination.route }
    return if (to > from) SlideDirection.Start else SlideDirection.End
}

private fun NavHostController.select(tab: Tab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
