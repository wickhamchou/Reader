package com.wh.reader.feature.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import com.wh.reader.R
import com.wh.reader.data.datasource.formats.BookImage
import com.wh.reader.data.datasource.formats.MAX_RENDER_WIDTH
import com.wh.reader.data.datasource.formats.PageSize
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val renderQueue = Dispatchers.IO.limitedParallelism(2)
private val placeholder = PageSize(3, 4)

internal fun PageSize.rowHeight(availableWidth: Int): Int {
    // Do not let a thumbnail strip force thousands of rows into view, or a long comic
    // overflow the packed width/height constraints. The image fits inside this box.
    val natural = (availableWidth.toDouble() * height / width).roundToInt()
    val heightPx = natural.coerceIn((availableWidth / 32).coerceIn(1, 128), 32_000)
    return Constraints.fitPrioritizingWidth(0, availableWidth, 0, heightPx).maxHeight
}

@Composable
internal fun BookImageRow(image: BookImage, modifier: Modifier, onHeightReady: (Int) -> Unit = {}) {
    ImageStrip(image, null, null, modifier, false, onHeightReady)
}

@Composable
internal fun FixedPageRow(
    first: BookImage,
    second: BookImage?,
    zoom: PageZoomState,
    modifier: Modifier = Modifier,
    doublePage: Boolean = false,
    onHeightReady: (Int) -> Unit = {},
) {
    ImageStrip(first, second, zoom, modifier, doublePage || second != null, onHeightReady)
}

@Composable
private fun ImageStrip(
    first: BookImage, second: BookImage?, zoom: PageZoomState?, modifier: Modifier,
    doublePage: Boolean, onHeightReady: (Int) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val viewport = constraints.maxWidth
        val column = viewport / (if (doublePage) 2f else 1f)
        val pageWidth = (column * (zoom?.scale ?: 1f)).roundToInt().coerceAtLeast(1)
        val target = (column * (zoom?.renderScale ?: 1f)).roundToInt().coerceIn(1, MAX_RENDER_WIDTH)
        val left = loadPage(first, target)
        val right = second?.let { loadPage(it, target) }
        val leftHeight = left.height(pageWidth)
        val rightHeight = right?.height(pageWidth) ?: 0
        val height = constraints.constrainHeight(maxOf(leftHeight, rightHeight))
        if (left.ready && right?.ready != false) {
            LaunchedEffect(first, second, height) { onHeightReady(height) }
        }
        // Measure both pages at their actual zoomed width. Keeping the parent as wide as
        // the viewport allows horizontal panning without changing LazyColumn's constraints.
        Layout(content = {
            PageImage(left)
            if (right != null) PageImage(right)
        }) { items, _ ->
            val a = items.first().measure(Constraints.fixed(pageWidth, minOf(height, leftHeight)))
            val b = items.getOrNull(1)?.measure(Constraints.fixed(pageWidth, minOf(height, rightHeight)))
            layout(viewport, height) {
                val x = zoom?.rowLeft(viewport, pageWidth * items.size) ?: 0
                a.place(x, 0)
                b?.place(x + pageWidth, 0)
            }
        }
    }
}

private class PageBitmap(val size: PageSize?, val result: Result<Bitmap?>?) {
    val ready get() = size != null || result != null
    fun height(width: Int) = (size ?: placeholder).rowHeight(width)
}

@Composable
private fun loadPage(image: BookImage, target: Int): PageBitmap = key(image) {
    var size by remember { mutableStateOf(image.size) }
    val result by produceState<Result<Bitmap?>?>(null, target) {
        // Changing the render resolution keeps the previous bitmap visible. A failed
        // high-resolution decode should not discard a usable lower-resolution image.
        val next = withContext(renderQueue) { runCatching { image.render(target) { size = it } } }
        if (value?.getOrNull() == null || next.getOrNull() != null) value = next
    }
    PageBitmap(size, result)
}

@Composable
private fun PageImage(page: PageBitmap) {
    val bitmap = page.result?.getOrNull()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            page.result == null -> CircularProgressIndicator()
            bitmap == null -> Text(stringResource(R.string.reader_image_failed))
            else -> Image(
                remember(bitmap) { bitmap.asImageBitmap() },
                stringResource(R.string.reader_book_image),
                Modifier.fillMaxSize(),
            )
        }
    }
}
