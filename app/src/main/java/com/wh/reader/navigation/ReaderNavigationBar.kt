package com.wh.reader.navigation

import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.ui.hapticClick

internal enum class Tab(val route: String, @param:StringRes val label: Int) {
    Library("library", R.string.library),
    History("history", R.string.history),
    Settings("settings", R.string.settings),
}

@Composable
internal fun ReaderNavigationBar(
    currentRoute: String,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val surface = MaterialTheme.colorScheme.surface
    NavigationBar(
        modifier = modifier,
        containerColor = if (surface == Color.Black) surface else NavigationBarDefaults.containerColor,
        tonalElevation = 0.dp,
        // The system bars return after the reader exits. Reserve their space during the slide.
        windowInsets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) {
        Tab.entries.forEach { tab ->
            val selected = currentRoute == tab.route
            NavigationBarItem(
                selected = selected,
                onClick = if (selected) ({}) else hapticClick { onSelect(tab) },
                icon = { TabIcon(tab, selected) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}

@Composable
private fun TabIcon(tab: Tab, selected: Boolean) {
    val progress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = when (tab) {
            Tab.Library -> tween(540)
            Tab.History -> tween(500, easing = FastOutSlowInEasing)
            Tab.Settings -> tween(340, delayMillis = if (selected) 80 else 0)
        },
        label = "${tab.route} icon",
    )
    when (tab) {
        Tab.Library -> Box {
            Icon(painterResource(R.drawable.ic_auto_stories), null)
            Icon(painterResource(R.drawable.ic_book_leaf), null, Modifier.graphicsLayer {
                // The page pivots at the spine in the book's 24 × 24 viewport.
                transformOrigin = TransformOrigin(11f / 24f, .5f)
                rotationY = -90f * (1f - progress)
                translationY = -size.height * .4f * progress * (1f - progress)
            })
        }
        Tab.History -> Box {
            Icon(painterResource(R.drawable.ic_history_hands), null)
            Icon(painterResource(R.drawable.ic_history_dial), null, Modifier.graphicsLayer {
                rotationZ = -360f * progress
            })
        }
        Tab.Settings -> Box(Modifier.graphicsLayer { rotationZ = 90f * progress }) {
            Icon(painterResource(R.drawable.ic_settings), null, Modifier.graphicsLayer {
                alpha = (1f - progress).coerceIn(0f, 1f)
            })
            Icon(painterResource(R.drawable.ic_settings_filled), null, Modifier.graphicsLayer {
                alpha = progress.coerceIn(0f, 1f)
            })
        }
    }
}
