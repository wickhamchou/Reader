package com.wh.reader.feature.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wh.reader.R
import com.wh.reader.core.designsystem.Paper
import com.wh.reader.core.designsystem.ReadingPaper
import com.wh.reader.core.designsystem.ReadingStyle
import com.wh.reader.core.designsystem.ReadingTheme
import com.wh.reader.core.designsystem.colors
import com.wh.reader.core.ui.hapticClick

@Composable
internal fun ThemeOptions(
    style: ReadingStyle,
    wide: Boolean,
    change: (ReadingStyle) -> Unit,
    pick: (AssetTarget) -> Unit,
) {
    val active = style.darkSlot(isSystemInDarkTheme())
    ReaderOptionGroup {
        ReaderSwitch(R.string.reading_follow_system, style.followSystem) { enabled ->
            // Turning automatic switching off pins the currently displayed profile.
            change(style.copy(followSystem = enabled, manualDark = active))
        }
        if (!style.followSystem) ProfileOptions(style, active, wide, change, pick)
    }
    if (!style.followSystem) return
    for (dark in listOf(false, true)) key(dark) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (dark) R.string.reading_dark_profile else R.string.reading_light_profile),
                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            )
            if (dark == active) Text(
                stringResource(R.string.reading_current), color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        ReaderOptionGroup { ProfileOptions(style, dark, wide, change, pick) }
    }
}

@Composable
private fun ProfileOptions(
    style: ReadingStyle,
    dark: Boolean,
    wide: Boolean,
    change: (ReadingStyle) -> Unit,
    pick: (AssetTarget) -> Unit,
) {
    val paper = style.paper(dark)
    val update = { next: ReadingPaper -> change(style.withPaper(dark, next)) }
    ReaderOption(title = R.string.reading_background_type) {
        ChoiceGroup(listOf(false, true), paper.useImage, { update(paper.copy(useImage = it)) }) {
            Text(stringResource(if (it) R.string.reading_image else R.string.reading_solid))
        }
    }
    if (paper.useImage) {
        ImageOptions(paper, update) { pick(if (dark) AssetTarget.DarkImage else AssetTarget.LightImage) }
    } else {
        SolidOptions(paper, wide, update)
    }
}

@Composable
private fun ImageOptions(paper: ReadingPaper, update: (ReadingPaper) -> Unit, pick: () -> Unit) {
    val image = paper.image
    ReaderOption {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (image != null) {
                Image(image.bitmap, null, Modifier.size(60.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
            }
            FilledTonalButton(onClick = hapticClick(pick)) {
                Text(stringResource(if (image == null) R.string.reading_pick_image else R.string.reading_replace_image))
            }
            if (image != null) TextButton(onClick = hapticClick { update(paper.copy(image = null)) }) {
                Text(stringResource(R.string.reading_remove_image))
            }
        }
    }
    if (image != null) Transparency(R.string.reading_image_alpha, paper.imageTransparency) {
        update(paper.copy(imageTransparency = it))
    }
}

@Composable
private fun Transparency(@StringRes title: Int, value: Int, change: (Int) -> Unit) {
    ReaderOption {
        Adjustment(title, stringResource(R.string.reading_transparency, value), value, 0..100, onChange = change)
    }
}

@Composable
private fun SolidOptions(paper: ReadingPaper, wide: Boolean, update: (ReadingPaper) -> Unit) {
    val largeText = LocalDensity.current.fontScale > 1.3f
    val rows = when {
        wide -> ReadingTheme.entries.chunked(4)
        largeText -> ReadingTheme.entries.chunked(2)
        else -> listOf(ReadingTheme.entries.take(2)) + ReadingTheme.entries.drop(2).chunked(3)
    }
    ReaderOption(title = R.string.reading_paper_colors) {
        Column(
            Modifier.fillMaxWidth().selectableGroup().padding(top = 8.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { theme ->
                        val candidate = paper.copy(theme = theme)
                        ThemeChoice(candidate, theme == paper.theme, Modifier.weight(1f)) { update(candidate) }
                    }
                }
            }
        }
    }
    when (paper.theme) {
        ReadingTheme.MonetLight, ReadingTheme.MonetDark ->
            Transparency(R.string.reading_monet_alpha, paper.monetTransparency) {
                update(paper.copy(monetTransparency = it))
            }
        ReadingTheme.Custom -> {
            ColorField(R.string.reading_background, paper.background, { it.background }) {
                update(paper.copy(background = it))
            }
            ColorField(R.string.reading_foreground, paper.foreground, { it.foreground }) {
                update(paper.copy(foreground = it))
            }
        }
        else -> Unit
    }
}

@Composable
private fun ThemeChoice(paper: ReadingPaper, active: Boolean, modifier: Modifier, select: () -> Unit) {
    val page = paper.colors()
    val shape = if (active) MaterialTheme.shapes.large else MaterialTheme.shapes.small
    Surface(
        selected = active,
        onClick = hapticClick(select),
        modifier = modifier.heightIn(min = 52.dp).border(
            if (active) 2.dp else 1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            shape,
        ),
        shape = shape,
        color = page.background,
        contentColor = page.foreground,
    ) {
        Row(
            Modifier.padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (active) Icon(painterResource(R.drawable.ic_book_check), null, Modifier.size(16.dp))
            Text(stringResource(paper.theme.label), style = MaterialTheme.typography.titleSmall)
        }
    }
}

private fun Int.hex() = (this and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

private fun String.toInk(): Int? {
    if (length != 6 || !all { it in "0123456789ABCDEFabcdef" }) return null
    return toInt(16) or 0xFF000000.toInt()
}

@Composable
private fun ColorField(
    @StringRes title: Int, value: Int, component: (Paper) -> Color, change: (Int) -> Unit,
) {
    var hex by rememberSaveable { mutableStateOf(value.hex()) }
    val label = stringResource(title)
    val invalid = hex.toInk() == null
    ReaderOption {
        OutlinedTextField(
            value = hex,
            onValueChange = {
                hex = it.trim().removePrefix("#")
                hex.toInk()?.let(change)
            },
            label = { Text(label) },
            prefix = { Text("#") },
            modifier = Modifier.fillMaxWidth(),
            isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            singleLine = true,
        )
        if (invalid) {
            Text(
                stringResource(R.string.reading_hex_error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ReadingTheme.entries.filterNot { it == ReadingTheme.Custom }.forEach { theme ->
                val color = component(ReadingPaper(theme = theme).colors()).toArgb()
                val match = hex.toInk() == color
                val description = stringResource(R.string.reading_swatch, label, stringResource(theme.label), color.hex())
                Box(
                    modifier = Modifier.size(48.dp)
                        .semantics { contentDescription = description }
                        .selectable(match, role = Role.RadioButton, onClick = hapticClick { hex = color.hex(); change(color) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Spacer(
                        Modifier.size(if (match) 40.dp else 32.dp)
                            .border(
                                if (match) 3.dp else 1.dp,
                                if (match) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                CircleShape,
                            )
                            .background(Color(color), CircleShape),
                    )
                }
            }
        }
    }
}
