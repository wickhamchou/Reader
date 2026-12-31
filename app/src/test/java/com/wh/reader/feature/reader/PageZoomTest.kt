package com.wh.reader.feature.reader

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class PageZoomTest {
    @Test
    fun pinchingAwayFromCenterKeepsTheTouchedPointUnderTheFingers() {
        val zoom = PageZoomState()
        val scroll = zoom.transform(1000, 200, Offset(300f, 400f), Offset(20f, -45f), 2f)
        val left = zoom.rowLeft(1000, 2000)
        // The content point (300, 600) now appears at the new midpoint (320, 355).
        assertEquals(320, left + 2 * 300)
        assertEquals(355, 2 * 600 - scroll)
        assertEquals(1f, zoom.renderScale, 0f)
        zoom.finishGesture()
        assertEquals(2f, zoom.renderScale, 0f)
        assertEquals(200, zoom.transform(1000, scroll, Offset(320f, 355f), Offset(-20f, 45f), .5f))
        assertEquals(0, zoom.rowLeft(1000, 1000))
    }

    @Test
    fun aSpreadCanPanToBothEdgesWithoutLosingItsSingleLastPage() {
        val zoom = PageZoomState()
        assertEquals(250, zoom.rowLeft(1000, 500))
        zoom.transform(1000, 0, Offset.Zero, Offset(-7000f, 0f), 10f)
        assertEquals(4f, zoom.scale, 0f)
        assertEquals(-3000, zoom.rowLeft(1000, 4000))
        assertEquals(-1000, zoom.rowLeft(1000, 2000))
        zoom.transform(1000, 0, Offset.Zero, Offset(300f, 0f), 1f)
        assertEquals(-900, zoom.rowLeft(1000, 2000))
        zoom.transform(1000, 0, Offset.Zero, Offset(7000f, 0f), 1f)
        assertEquals(0, zoom.rowLeft(1000, 4000))
        assertEquals(0, zoom.rowLeft(1000, 2000))
        zoom.transform(1000, 0, Offset.Zero, Offset.Zero, .001f)
        assertEquals(.5f, zoom.scale, 0f)
        assertEquals(250, zoom.rowLeft(1000, 500))
        assertEquals(375, zoom.rowLeft(1000, 250))
    }

    @Test
    fun halfWidthCentersAndKeepsTheOriginalFocalPointAcrossFitWidth() {
        val zoom = PageZoomState()
        val focus = Offset(350f, 450f)
        var scroll = zoom.transform(1000, 750, focus, Offset(400f, 0f), .4f)
        zoom.finishGesture()
        assertEquals(.5f, zoom.renderScale, 0f)
        assertEquals(250, zoom.rowLeft(1000, 500))
        assertEquals(150, scroll)

        // From 0.5x to 2x in four events: the touched point starts 100px from the
        // left of the image. At four times the width it must be 400px from its left.
        for (factor in listOf(1.5f, 4f / 3f, 1.5f, 4f / 3f)) {
            scroll = zoom.transform(1000, scroll, focus, Offset.Zero, factor)
        }
        zoom.finishGesture()
        assertEquals(2f, zoom.scale, .001f)
        assertEquals(350, zoom.rowLeft(1000, 2000) + 400)
        assertEquals(450, 2400 - scroll)
        zoom.transform(1000, scroll, focus, Offset(25f, 0f), 1f)
        assertEquals(-25, zoom.rowLeft(1000, 2000))
    }

    @Test
    fun expandingAShortCenteredPageAccountsForTheTopInset() {
        val zoom = PageZoomState()
        zoom.transform(1000, 0, Offset.Zero, Offset.Zero, .5f)
        zoom.finishGesture()
        // A 600px page in a 1000px viewport has a 200px top inset. Doubling it
        // puts the page midpoint 600px down, requiring 100px of vertical scroll.
        assertEquals(100, zoom.transform(1000, -200, Offset(500f, 500f), Offset.Zero, 2f))
    }
}
