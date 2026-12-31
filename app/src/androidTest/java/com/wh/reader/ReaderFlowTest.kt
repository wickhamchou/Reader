package com.wh.reader

import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.view.WindowInsets
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.createBitmap
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.database.ReadingProgress
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReaderApplication
    private val title = "续读${UUID.randomUUID()}"
    private val source = File(app.cacheDir, "$title.txt")
    private val heading = "第一章 远行"
    private val text = buildString {
        appendLine(heading)
        repeat(1_200) { appendLine("沿河第${it + 1}里，山色入帘。") }
        append(title)
    }
    private var importedId: Long? = null

    @After
    fun removeSample() {
        importedId?.let { runBlocking { app.library.remove(setOf(it)) } }
        source.delete()
    }

    @Test
    fun droppingManyShortParagraphsDoesNotRunAwayToTheEndOfTheBook() {
        source.writeText(buildString {
            repeat(6_000) { appendLine("短段第${it}行，走过河畔的石阶。") }
            append(title)
        })
        importedId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        openFromShelf()
        awaitPassage("短段第0行")
        // Advance one window at a time, crossing three 4 KiB block boundaries. The third
        // move drops the first block (over 200 rows) from the visible list.
        val list = compose.onNodeWithTag("reader-text")
        for (index in listOf(260, 520, 780)) {
            list.performScrollToIndex(index)
            awaitPassage("短段第${index}行")
        }
        pressBack()
        val saved = awaitCheckpoint(checkNotNull(importedId), after = 0f)
        assertTrue("Unexpected progress: $saved", saved.progress in 0.11f..0.14f)
        openFromShelf()
        awaitPassage("短段第780行")
        pressBack()
    }

    @Test
    fun draggingTheSliderPreviewsDistantPassagesBeforeLiftingTheFinger() {
        source.writeText(buildString {
            repeat(10_000) { appendLine("沿途路标${it.toString().padStart(4, '0')}，江面有雾。") }
        })
        importedId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        openFromShelf()
        awaitPassage("沿途路标0000")
        compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
        val widths = listOf("目录", "排版", "自动滚屏").map {
            compose.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().size.width
        }
        assertTrue("按钮宽度不等：$widths", widths.max() - widths.min() <= 1)
        val slider = compose.onNodeWithContentDescription("阅读进度")
        fun verifyPreview(expected: Float) {
            fun progress() = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            val value = progress()
            assertEquals(expected, value, .05f)
            val line = (10_000 * value).toInt() + 2
            awaitPassage("沿途路标$line")
        }
        slider.performTouchInput {
            // The slider's accessibility bounds include extra space outside the track.
            down(Offset(width * .15f, centerY))
            for (step in 4..10) moveTo(Offset(width * .05f * step, centerY))
        }
        try {
            verifyPreview(.5f)
            slider.performTouchInput {
                moveTo(Offset(width * .25f, centerY))
                moveTo(Offset(width * .8f, centerY))
            }
            verifyPreview(.8f)
        } finally {
            slider.performTouchInput { up() }
        }
        verifyPreview(.8f)
        pressBack()
    }

    @Test
    fun autoScrollAdvancesThenPausesOnTouchAndStopsAtTheEnd() {
        source.writeText(text)
        importedId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        openFromShelf()
        awaitPassage(heading)
        val list = compose.onNodeWithTag("reader-text")
        fun offset() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        list.performTouchInput { click(center) }
        compose.waitForIdle()
        val start = offset()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNode(hasText("自动滚屏") and hasClickAction()).performClick()
            compose.mainClock.advanceTimeBy(1_500)
            assertTrue(offset() > start)
            list.performTouchInput { click(center) }
            compose.mainClock.advanceTimeBy(600)
            compose.onNodeWithContentDescription("滚屏速度").assertExists()
            val paused = offset()
            compose.mainClock.advanceTimeBy(500)
            assertEquals(paused, offset(), .01f)
            compose.onNodeWithText("继续滚屏").performClick()
            compose.mainClock.advanceTimeBy(1_500)
            assertTrue(offset() > paused)
            list.performTouchInput { click(center) }
            compose.mainClock.advanceTimeBy(600)
            compose.onNodeWithText("停止滚屏").performClick()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        list.performTouchInput { click(center) }
        compose.onNodeWithContentDescription("阅读进度").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.waitUntil("书末段落出现", 5_000) {
            compose.onAllNodes(hasText(title)).fetchSemanticsNodes().size == 2
        }
        compose.onNodeWithText("自动滚屏").performClick()
        awaitPassage("已到书末")
        pressBack()
    }

    @Test
    fun scrollingSurvivesActivityRecreationAndReopeningFromLibrary() {
        source.writeText(text)
        val id = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        importedId = id
        openFromShelf()
        awaitPassage(heading)
        scrollForward()

        compose.activityRule.scenario.recreate()
        val first = awaitCheckpoint(id, after = 0f)
        assertRestored(first)
        scrollForward()
        pressBack()
        val saved = awaitCheckpoint(id, after = first.progress)
        assertTrue(saved.currentPosition > first.currentPosition)
        assertTrue(saved.totalReadingTime > first.totalReadingTime)
        assertEquals(1, runBlocking { app.library.history.first().count { it.book.id == id } })

        openFromShelf()
        assertRestored(saved)
        pressBack()
        compose.onNode(hasText("书架") and hasClickAction()).assertIsSelected()
    }

    @Test
    fun jumpingToTheLastScreenDoesNotMarkTheBookFinished() {
        val marker = "终点的钟声"
        val content = text + "\n$marker"
        source.writeText(content)
        val id = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        importedId = id
        openFromShelf()
        awaitPassage(heading)
        compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
        val slider = compose.onNodeWithContentDescription("阅读进度")
        val nearEnd = .998f
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(nearEnd) }
        awaitPassage(marker)
        pressBack()
        val saved = awaitCheckpoint(id, after = .99f)
        assertEquals((content.length * nearEnd.toDouble()).roundToLong(), saved.currentPosition)

        openFromShelf()
        awaitPassage(marker)
        compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.waitUntil("跳到文末", 5_000) {
            slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current == 1f
        }
        pressBack()
        assertEquals(content.length.toLong(), awaitCheckpoint(id, after = .999f).currentPosition)
    }

    @Test
    fun readerMoreMenuOrdersTextActionsAndBackOnlyClosesTheMenu() {
        source.writeText(text)
        importedId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        openFromShelf()
        awaitPassage(heading)
        compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
        val more = compose.onNodeWithContentDescription("更多")
        val search = compose.onNode(hasText("搜索") and hasClickAction())
        val names = compose.onNode(hasText("名字替换") and hasClickAction())
        compose.onNodeWithContentDescription("搜索正文").assertDoesNotExist()
        compose.onNodeWithContentDescription("名字替换").assertDoesNotExist()
        search.assertDoesNotExist()
        names.assertDoesNotExist()
        more.performClick()
        compose.waitUntil("显示阅读菜单", 5_000) { search.isDisplayed() && names.isDisplayed() }
        assertTrue(
            "搜索应排在名字替换上方",
            search.fetchSemanticsNode().boundsInRoot.bottom <= names.fetchSemanticsNode().boundsInRoot.top,
        )
        pressBack()
        compose.waitUntil("返回键只收起菜单", 5_000) {
            more.isDisplayed() && !search.isDisplayed() && !names.isDisplayed()
        }
        compose.onNodeWithContentDescription("退出阅读").performClick()
    }

    @Test
    fun secondPageSearchHitOpensAndRestoresTheExactOccurrence() {
        val sample = buildString {
            repeat(135) { index ->
                appendLine("行记 ${index + 1}：渡船停在河岸旁。")
                appendLine("从这里沿石阶而上就能看见老街，屋檐的雨珠还在滴落。".repeat(4))
            }
        }
        source.writeText(sample)
        val id = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        importedId = id
        openFromShelf()
        compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNode(hasText("搜索") and hasClickAction()).performClick()
        val query = compose.onNode(hasSetTextAction())
        compose.waitUntil("菜单收起并显示搜索框", 5_000) {
            query.isDisplayed() && !compose.onNodeWithText("名字替换").isDisplayed()
        }
        query.performTextInput("渡船")
        query.performImeAction()
        awaitPassage("共 135 处")
        compose.onNodeWithContentDescription("下一页").performClick()
        awaitPassage("第 2 页")
        val hit = compose.onNode(hasText("61") and hasClickAction())
        compose.waitUntil("第二页首条结果可点击", 5_000) { hit.isDisplayed() }
        hit.performClick()
        compose.waitUntil("跳回正文", 5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        awaitPassage("行记 61：渡船")
        compose.waitUntil("搜索面板和输入法关闭后恢复主窗口焦点", 5_000) {
            compose.runOnUiThread {
                compose.activity.hasWindowFocus() &&
                    !compose.activity.window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.ime())
            }
        }
        pressBack()
        compose.onNode(hasText("书架") and hasClickAction()).assertIsSelected()
        val saved = awaitCheckpoint(id, after = 0f)
        assertEquals(sample.indexOf("渡船", sample.indexOf("行记 61：")).toLong(), saved.currentPosition)
        openFromShelf()
        awaitPassage("行记 61：渡船")
        pressBack()
    }

    @Test
    fun closingContentsReturnsDirectlyToTheText() {
        source.writeText(text)
        importedId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        openFromShelf()
        awaitPassage(heading)
        val list = compose.onNodeWithTag("reader-text")
        list.performTouchInput { click(center) }
        compose.onNode(hasText("目录") and hasClickAction()).performClick()
        compose.waitUntil("显示目录", 5_000) { compose.onNodeWithText("关闭").isDisplayed() }
        pressBack()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("退出阅读").assertDoesNotExist()
        compose.onNodeWithContentDescription("阅读进度").assertDoesNotExist()
        awaitPassage(heading)
        list.performTouchInput { click(center) }
        compose.onNodeWithContentDescription("退出阅读").performClick()
    }

    @Test
    fun systemBarsOverlayTheFullPageAndCanBeShownIndependently() {
        val last = "行至水穷处。"
        source.writeText(buildString {
            appendLine(heading)
            repeat(100) { appendLine("沿岸第${it + 1}里。") }
            appendLine(last)
        })
        importedId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        openFromShelf()
        awaitPassage(heading)
        val list = compose.onNodeWithTag("reader-text")
        val decor = compose.activity.window.decorView
        fun assertBars(status: Boolean, navigation: Boolean) {
            compose.waitUntil("状态栏=$status，导航栏=$navigation", 5_000) {
                compose.runOnUiThread {
                    val insets = decor.rootWindowInsets
                    insets.isVisible(WindowInsets.Type.statusBars()) == status &&
                        insets.isVisible(WindowInsets.Type.navigationBars()) == navigation
                }
            }
        }
        fun changeLayout(vararg toggles: String, zeroMargins: Boolean = false) {
            list.performTouchInput { click(center) }
            compose.onNode(hasText("排版") and hasClickAction()).performClick()
            compose.waitUntil("显示阅读设置", 5_000) { compose.onNodeWithText("文字").isDisplayed() }
            compose.onNode(hasText("排版") and hasClickAction()).performClick()
            if (zeroMargins) {
                for (label in listOf("上边距", "下边距")) {
                    compose.onNodeWithContentDescription(label).performScrollTo()
                        .performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
                }
            }
            for (label in toggles) compose.onNodeWithText(label).performScrollTo().performClick()
            compose.onNodeWithContentDescription("关闭").performClick()
            compose.waitUntil("显示阅读控制栏", 5_000) { compose.onNodeWithContentDescription("退出阅读").isDisplayed() }
            list.performTouchInput { click(center) }
            compose.waitForIdle()
        }
        fun assertFullPage() {
            val bounds = list.fetchSemanticsNode().boundsInWindow
            assertEquals(0f, bounds.top, 1f)
            assertEquals(decor.height.toFloat(), bounds.bottom, 1f)
            assertEquals(0f, compose.onNodeWithText(heading).fetchSemanticsNode().boundsInWindow.top, 1f)
        }
        assertBars(false, false)
        changeLayout("显示状态栏", zeroMargins = true)
        assertBars(true, false)
        assertFullPage()
        changeLayout("显示状态栏", "显示导航栏")
        assertBars(false, true)
        assertFullPage()
        changeLayout("显示状态栏")
        assertBars(true, true)
        assertFullPage()
        list.performScrollToIndex(101)
        awaitPassage(last)
        assertEquals(decor.height.toFloat(), compose.onNodeWithText(last).fetchSemanticsNode().boundsInWindow.bottom, 1f)
        changeLayout("显示状态栏", "显示导航栏")
        assertBars(false, false)
        pressBack()
        assertBars(true, true)
    }

    @Test
    fun styleSheetStopsWhereReleasedAndKeepsItsHeightAcrossTabs() {
        source.writeText(text)
        importedId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        openFromShelf()
        awaitPassage(heading)
        compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
        compose.onNode(hasText("排版") and hasClickAction()).performClick()
        compose.waitUntil("显示阅读设置", 5_000) { compose.onNodeWithText("文字").isDisplayed() }
        compose.waitForIdle() // The outgoing toolbar has a separate grip with the same tag.

        val handle = compose.onNodeWithTag("reader-sheet-handle")
        fun top() = handle.fetchSemanticsNode().boundsInWindow.top
        val initial = top()
        assertTrue("Expected space above the sheet: $initial", initial > 0f)
        // Distances are relative to available space so the three release points remain
        // distinct on smaller displays and never hit the full-height or minimum stops.
        listOf(-.23f to "排版", -.17f to "主题", .27f to "文字").forEach { (fraction, tab) ->
            val before = top()
            val dy = initial * fraction
            handle.performTouchInput {
                swipe(center, center + Offset(0f, dy), durationMillis = 360)
            }
            compose.waitForIdle()
            val released = top()
            assertEquals("把手松开后吸附到了其他高度", before + dy, released, initial * .04f)
            compose.onNode(hasText(tab) and hasClickAction()).performClick().assertIsSelected()
            compose.waitForIdle()
            assertEquals("切换到“$tab”时面板高度改变", released, top(), 2f)
        }
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("退出阅读").performClick()
        compose.onNode(hasText("书架") and hasClickAction()).assertIsSelected()
    }

    private fun openFromShelf() {
        val book = compose.onNode(hasText(title) and hasClickAction())
        compose.waitUntil("书籍显示在书架", 10_000) { book.isDisplayed() }
        compose.onNode(hasText("书架") and hasClickAction()).assertIsSelected()
        book.performClick()
        compose.waitUntil("进入阅读器", 10_000) { compose.onNodeWithTag("reader-text").isDisplayed() }
        compose.onNode(hasText("书架") and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun comicSpreadsSupportPinchPanAndCenteredOddPage() {
        val cbz = File(app.cacheDir, "$title.cbz")
        try {
            ZipOutputStream(cbz.outputStream()).use { out ->
                val image = createBitmap(160, 280)
                repeat(9) {
                    out.putNextEntry(ZipEntry("$it.png"))
                    image.eraseColor(0xff314a60.toInt() + it * 0x101010)
                    image.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.closeEntry()
                }
                image.recycle()
            }
            importedId = runBlocking { app.library.importBook(Uri.fromFile(cbz)) }
            openFromShelf()
            val list = compose.onNodeWithTag("reader-text")
            val pictures = compose.onAllNodes(hasContentDescription("书页图片"), useUnmergedTree = true)
            val width = list.fetchSemanticsNode().size.width
            fun images() = pictures.fetchSemanticsNodes().filter { it.boundsInRoot.width > 0 }
            fun pinchPage(from: Float, to: Float) = list.performTouchInput {
                val a = Offset(width * from, centerY)
                val b = Offset(width * to, centerY)
                pinch(a, b, Offset(width - a.x, centerY), Offset(width - b.x, centerY))
            }
            compose.waitUntil("单页漫画", 5_000) { images().any { it.size.width == width } }
            pinchPage(.1f, .4f)
            compose.waitUntil("单页缩至半宽并居中", 5_000) {
                val viewport = list.fetchSemanticsNode().boundsInRoot
                images().any {
                    kotlin.math.abs(it.size.width * 2 - width) <= 1 &&
                        kotlin.math.abs(it.boundsInRoot.center.x - viewport.center.x) < 2
                }
            }
            compose.onNodeWithContentDescription("阅读进度").assertDoesNotExist()
            list.performTouchInput { click(center) }
            compose.onNodeWithContentDescription("更多").assertDoesNotExist()
            compose.onNode(hasText("排版") and hasClickAction()).performClick()
            compose.waitUntil("显示双页视图开关", 5_000) { compose.onNodeWithText("双页视图").isDisplayed() }
            compose.onNodeWithText("双页视图").performClick()
            compose.onNodeWithContentDescription("关闭").performClick()
            compose.waitForIdle()
            list.performTouchInput { click(center) }
            compose.waitUntil("两页并排", 5_000) {
                val pair = images().sortedBy { it.positionInRoot.y }.take(2)
                pair.size == 2 && pair[0].positionInRoot.y == pair[1].positionInRoot.y &&
                    pair[0].positionInRoot.x != pair[1].positionInRoot.x &&
                    pair.all { kotlin.math.abs(it.size.width * 2 - width) <= 1 }
            }
            pinchPage(.35f, .12f)
            compose.waitUntil("双指放大", 5_000) { images().any { it.size.width > width } }
            compose.onNodeWithContentDescription("阅读进度").assertDoesNotExist()
            fun left() = images().minOf { it.positionInRoot.x }
            val x = left()
            list.performTouchInput { swipe(center, center + Offset(width * .16f, 0f)) }
            assertTrue(left() > x + width * .08f)
            pinchPage(.1f, .45f)
            compose.waitUntil("双页缩至半宽，两侧留出相等背景", 5_000) {
                val pair = images().sortedBy { it.positionInRoot.y }.take(2)
                val viewport = list.fetchSemanticsNode().boundsInRoot
                pair.size == 2 && pair[0].positionInRoot.y == pair[1].positionInRoot.y &&
                    pair.all { kotlin.math.abs(it.size.width * 4 - width) <= 2 } &&
                    kotlin.math.abs(pair.minOf { it.boundsInRoot.left } - viewport.left - width / 4f) < 2 &&
                    kotlin.math.abs(viewport.right - pair.maxOf { it.boundsInRoot.right } - width / 4f) < 2
            }
            compose.onNodeWithContentDescription("阅读进度").assertDoesNotExist()
            list.performTouchInput { click(center) }
            compose.onNode(hasText("目录") and hasClickAction()).performClick()
            val fourth = compose.onNode(hasText("3") and hasClickAction())
            compose.waitUntil("目录列出右侧第 4 页", 5_000) { fourth.isDisplayed() }
            fourth.performClick()
            compose.waitUntil("从右页目录跳转到整组页首", 5_000) {
                val top = list.fetchSemanticsNode().boundsInRoot.top
                !fourth.isDisplayed() && images().count { kotlin.math.abs(it.positionInRoot.y - top) <= 1 } == 2
            }
            list.performTouchInput { click(center) }
            compose.onNodeWithContentDescription("阅读进度")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
            compose.waitUntil("奇数末页居中", 5_000) {
                val page = images().maxByOrNull { it.positionInRoot.y } ?: return@waitUntil false
                val viewport = list.fetchSemanticsNode().boundsInRoot
                kotlin.math.abs(page.boundsInRoot.center.x - viewport.center.x) < 2 &&
                    kotlin.math.abs(page.boundsInRoot.bottom - viewport.bottom) < 2
            }
            pressBack()
        } finally {
            cbz.delete()
        }
    }

    @Test
    fun longPdfPageRestoresAnInteriorPointAndCanSeekToTheBottom() {
        val pdf = File(app.cacheDir, "$title.pdf")
        try {
            val doc = PdfDocument()
            try {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(150, 1350, 1).create())
                doc.finishPage(page)
                pdf.outputStream().use(doc::writeTo)
            } finally {
                doc.close()
            }
            val id = runBlocking { app.library.importBook(Uri.fromFile(pdf)) }
            importedId = id
            val list = compose.onNodeWithTag("reader-text")
            val slider = compose.onNodeWithContentDescription("阅读进度")
            fun offset() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            fun seek(fraction: Float) {
                list.performTouchInput { click(center) }
                slider.performSemanticsAction(SemanticsActions.SetProgress) { it(fraction) }
            }
            openFromShelf()
            seek(.32f)
            compose.waitUntil("跳至长页中段", 5_000) { offset() > 0f }
            compose.waitForIdle()
            val before = offset()
            pressBack()
            val saved = awaitCheckpoint(id, after = .3f)
            assertEquals(.32f, saved.progress, .001f)
            openFromShelf()
            compose.waitUntil("恢复页内进度", 5_000) { kotlin.math.abs(offset() - before) <= 2f }
            val image = compose.onNodeWithContentDescription("书页图片")
            compose.waitUntil("PDF 已渲染", 5_000) { image.isDisplayed() }
            val width = image.fetchSemanticsNode().size.width
            list.performTouchInput {
                val near = Offset(width * .15f, 0f)
                val far = Offset(width * .3f, 0f)
                pinch(center - near, center - far, center + near, center + far)
            }
            compose.waitUntil("PDF 放大并保持双指焦点", 5_000) {
                image.fetchSemanticsNode().size.width > width * 1.8f && offset() > before * 1.8f
            }
            compose.onNodeWithContentDescription("阅读进度").assertDoesNotExist()
            seek(1f)
            compose.waitUntil("跳至放大后长页底部", 5_000) {
                val bounds = list.fetchSemanticsNode().boundsInRoot
                offset() > before && image.fetchSemanticsNode().size.width > width * 1.8f &&
                    kotlin.math.abs(image.fetchSemanticsNode().positionInRoot.y +
                        image.fetchSemanticsNode().size.height - bounds.bottom) <= 2f
            }
            compose.onNodeWithText("自动滚屏").performClick()
            awaitPassage("已到书末")
            pressBack()
        } finally {
            pdf.delete()
        }
    }

    private fun scrollForward() {
        compose.onNodeWithTag("reader-text").performTouchInput {
            swipeUp(startY = height * .85f, endY = height * .15f, durationMillis = 450)
        }
        compose.waitForIdle()
        compose.onNodeWithText(heading, substring = true).assertIsNotDisplayed()
    }

    private fun awaitCheckpoint(id: Long, after: Float): ReadingProgress = runBlocking {
        withTimeout(10_000) {
            app.library.books.first { books -> books.any { it.id == id && it.progress > after } }
            checkNotNull(app.library.openBook(id).progress)
        }
    }

    private fun assertRestored(progress: ReadingProgress) {
        assertTrue(progress.currentPosition in 1L until text.length.toLong())
        // The anchor can be partially clipped. Its following short paragraph must be visible.
        val next = text.indexOf('\n', progress.currentPosition.toInt()) + 1
        awaitPassage(text.substring(next, text.indexOf('\n', next)))
        compose.onNodeWithText(heading, substring = true).assertIsNotDisplayed()
    }

    private fun awaitPassage(passage: String) {
        compose.waitUntil("正文显示：$passage", 10_000) {
            compose.onNodeWithText(passage, substring = true).isDisplayed()
        }
    }
}
