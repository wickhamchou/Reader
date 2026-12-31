package com.wh.reader

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoScrollGestureTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReaderApplication
    private val title = "滚屏手势${UUID.randomUUID()}"
    private val source = File(app.cacheDir, "$title.txt")
    private var originalSpeed: Int? = null
    private var bookId: Long? = null
    private val list get() = compose.onNodeWithTag("reader-text")
    private val speedSlider get() = compose.onNodeWithContentDescription("滚屏速度")

    private fun savedSpeed(test: (Int) -> Boolean): Int = runBlocking {
        withTimeout(5_000) { app.settings.state.filterNotNull().first { test(it.autoScrollSpeed) }.autoScrollSpeed }
    }

    private fun setSpeed(speed: Int) {
        app.settings.update { it.copy(autoScrollSpeed = speed) }
        savedSpeed { it == speed }
    }

    @Before
    fun openBook() {
        originalSpeed = savedSpeed { true }
        setSpeed(2)
        source.writeText(buildString {
            repeat(600) { appendLine("沿江路上，第${it + 1}盏灯。") }
        })
        bookId = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        val book = compose.onNode(hasText(title) and hasClickAction())
        compose.waitUntil("书籍导入完成", 10_000) { book.isDisplayed() }
        book.performClick()
        compose.waitUntil("正文显示", 10_000) { list.isDisplayed() }
        compose.mainClock.autoAdvance = false
        start()
    }

    @After
    fun cleanUp() {
        compose.mainClock.autoAdvance = true
        originalSpeed?.let(::setSpeed)
        bookId?.let { runBlocking { app.library.remove(setOf(it)) } }
        source.delete()
    }

    private fun start() {
        list.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(600)
        val label = hasText("自动滚屏") or hasContentDescription("自动滚屏")
        compose.onNode(label and hasClickAction()).performClick()
        compose.mainClock.advanceTimeBy(600)
    }

    private fun offset() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun verticalSwipe(from: Float, to: Float) {
        list.performTouchInput { swipe(Offset(centerX, height * from), Offset(centerX, height * to), 320) }
        compose.mainClock.advanceTimeBy(300)
    }

    private fun horizontalSwipe(from: Float, to: Float) {
        // Stay above the pause panel and away from the system back gesture regions.
        list.performTouchInput { swipe(Offset(width * from, height * .15f), Offset(width * to, height * .15f)) }
        compose.mainClock.advanceTimeBy(600)
    }

    @Test
    fun movingPageFreezesOnDownAndStaysThereThroughTapRelease() {
        val initial = offset()
        compose.mainClock.advanceTimeBy(500)
        val beforeDown = offset()
        assertTrue("按下前应正在滚动", beforeDown > initial)
        list.performTouchInput { down(Offset(centerX, height * .18f)) }
        compose.mainClock.advanceTimeBy(200)
        assertEquals("手指按下后正文应立即停住", beforeDown, offset(), 0f)
        speedSlider.assertIsNotDisplayed()
        list.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(750)
        speedSlider.assertIsDisplayed()
        assertEquals("松手打开暂停面板时正文不应再滚动", beforeDown, offset(), 0f)
        horizontalSwipe(.8f, .2f)
    }

    @Test
    fun longPressAndCancelledTouchOnlyHoldThePageUntilRelease() {
        fun hold() {
            val beforeDown = offset()
            list.performTouchInput { down(Offset(centerX, height * .18f)) }
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals("按住时正文应保持静止", beforeDown, offset(), 0f)
        }
        fun assertMoving() {
            val released = offset()
            compose.mainClock.advanceTimeBy(500)
            speedSlider.assertIsNotDisplayed()
            assertTrue("长按松手或取消触摸后应继续滚屏", offset() > released)
        }
        hold()
        list.performTouchInput {
            advanceEventTime(1_000)
            up()
        }
        assertMoving()
        hold()
        list.performTouchInput { cancel() }
        assertMoving()
        horizontalSwipe(.8f, .2f)
    }

    @Test
    fun pauseAndResumeKeepTheFirstLineAtTheSameScreenPosition() {
        // At zero speed the auto-scroll mode still runs, but no natural movement can
        // conceal a layout jump as the pause panel and system bars appear or disappear.
        verticalSwipe(.2f, .8f)
        savedSpeed { it == 0 }
        val first = compose.onNodeWithText("沿江路上，第1盏灯。", substring = true)
        fun lineTop() = first.fetchSemanticsNode().boundsInWindow.top
        val top = lineTop()
        fun tap() {
            list.performTouchInput { click(Offset(centerX, height * .18f)) }
            compose.mainClock.advanceTimeBy(750)
        }
        tap()
        speedSlider.assertIsDisplayed()
        assertEquals("暂停不应下移正文", top, lineTop(), 1f)
        tap()
        speedSlider.assertIsNotDisplayed()
        assertEquals("继续不应上移正文", top, lineTop(), 1f)
        horizontalSwipe(.8f, .2f)
        compose.onNodeWithText("滚屏已退出").assertIsDisplayed()
    }

    @Test
    fun tappingTextTogglesPauseButTwoFingersAndManualScrollingDoNotResume() {
        fun tapText() {
            list.performTouchInput { click(Offset(centerX, height * .18f)) }
            compose.mainClock.advanceTimeBy(750)
        }
        tapText()
        speedSlider.assertExists()
        val held = offset()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(held, offset(), .01f)
        tapText()
        speedSlider.assertIsNotDisplayed()
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("再次轻点正文应继续滚屏", offset() > held)

        tapText()
        speedSlider.assertExists()
        list.performTouchInput {
            // No finger travels beyond touch slop. Releasing the first finger last
            // must not turn a two-finger contact into a tap to resume.
            down(0, Offset(width * .4f, height * .18f))
            down(1, Offset(width * .6f, height * .18f))
            up(1)
            up(0)
        }
        compose.mainClock.advanceTimeBy(750)
        speedSlider.assertExists()
        val before = offset()
        verticalSwipe(.33f, .12f)
        compose.mainClock.advanceTimeBy(2_000)
        val after = offset()
        assertTrue("暂停时仍可手动拖动正文", after > before)
        speedSlider.assertExists()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(after, offset(), .01f)
        horizontalSwipe(.2f, .8f)
        speedSlider.assertIsNotDisplayed()
        compose.onNodeWithContentDescription("阅读进度").assertDoesNotExist()
    }

    @Test
    fun verticalSwipesAdjustWithoutDraggingThePageAndCanRestartFromZero() {
        verticalSwipe(.2f, .8f)
        savedSpeed { it == 0 }
        speedSlider.assertDoesNotExist()
        compose.onNodeWithText("滚屏速度 0% · 上滑继续").assertExists()
        val held = offset()
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(held, offset(), .01f)

        verticalSwipe(.8f, .2f)
        val raised = savedSpeed { it > 0 }
        compose.onNodeWithText("滚屏速度 $raised%").assertExists()
        val moving = offset()
        assertTrue("调速不应带动正文翻页", moving - held < list.fetchSemanticsNode().boundsInRoot.height / 8)
        compose.mainClock.advanceTimeBy(1_500)
        assertTrue(offset() > moving)
        verticalSwipe(.3f, .55f)
        savedSpeed { it in 1 until raised }
        speedSlider.assertDoesNotExist()

        list.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(600)
        val paused = offset()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(paused, offset(), .01f)
        speedSlider.performSemanticsAction(SemanticsActions.SetProgress) { it(60f) }
        compose.onNodeWithText("继续滚屏").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue(offset() > paused)
        savedSpeed { it == 60 }
        horizontalSwipe(.8f, .2f)
        val exited = offset()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(exited, offset(), .01f)
    }

    @Test
    fun horizontalSwipesExitRunningAndPausedModesAndRestoreNormalTouch() {
        val hint = compose.onNodeWithText("滚屏已退出")
        horizontalSwipe(.2f, .8f)
        hint.assertIsDisplayed()
        val exited = offset()
        compose.mainClock.advanceTimeBy(2_000)
        hint.assertIsNotDisplayed()
        assertEquals(exited, offset(), .01f)
        speedSlider.assertDoesNotExist()
        start()
        list.performTouchInput {
            val near = Offset(width * .08f, 0f)
            val far = Offset(width * .24f, 0f)
            pinch(center - near, center - far, center + near, center + far)
        }
        compose.mainClock.advanceTimeBy(600)
        speedSlider.assertExists()
        horizontalSwipe(.8f, .2f)
        hint.assertIsDisplayed()
        // The exit animation can keep an offscreen slider composed for a few frames.
        speedSlider.assertIsNotDisplayed()
        val before = offset()
        verticalSwipe(.8f, .2f)
        assertTrue("退出滚屏后应能正常拖动正文", offset() > before)
    }
}
