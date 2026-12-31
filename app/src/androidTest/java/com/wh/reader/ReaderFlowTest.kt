package com.wh.reader

import android.net.Uri
import android.view.WindowInsets
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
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
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.data.database.ReadingProgress
import java.io.File
import java.util.UUID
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
        compose.onNodeWithContentDescription("搜索正文").performClick()
        val query = compose.onNode(hasSetTextAction())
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
        pressBack()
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
