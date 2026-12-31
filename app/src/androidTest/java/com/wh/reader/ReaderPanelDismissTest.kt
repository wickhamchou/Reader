package com.wh.reader

import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowInsets
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderPanelDismissTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    // Let Android route the gesture to the active modal window, including its scrim.
    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            try {
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                instrumentation.sendPointerSync(event)
            } finally {
                event.recycle()
            }
        }
    }

    @Test fun tappingOutsideEachPanelReturnsToTextAndTheNextTapReopensBothBars() {
        val app = instrumentation.targetContext.applicationContext as ReaderApplication
        val title = "河畔${UUID.randomUUID()}"
        val source = File(app.cacheDir, "$title.txt")
        source.writeText("第一章 清晨\n" + "河面泛起细小的涟漪。\n".repeat(80) + title)
        val id = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        try {
            fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())
            compose.waitUntil("书籍显示在书架", 10_000) { button(title).isDisplayed() }
            button(title).performClick()
            val reader = compose.onNodeWithTag("reader-text")
            val back = compose.onNodeWithContentDescription("退出阅读")
            val progress = compose.onNodeWithContentDescription("阅读进度")
            val overlays = compose.onAllNodes(
                hasContentDescription("退出阅读") or hasContentDescription("阅读进度") or
                    hasTestTag("reader-sheet-handle") or isDialog() or hasText("搜索") or
                    hasText("名字替换") or hasText("搜索正文") or hasText("目录") or
                    hasText("导入") or hasText("目录识别规则"),
            )
            val metrics = compose.activity.windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val top = bounds.top + metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout(),
            ).top
            fun checkAndReopen(label: String) {
                compose.waitUntil("$label：只显示正文", 10_000) {
                    reader.isDisplayed() && overlays.fetchSemanticsNodes().isEmpty() &&
                        compose.runOnUiThread { compose.activity.hasWindowFocus() }
                }
                tap(bounds.exactCenterX(), bounds.exactCenterY())
                compose.waitUntil("$label：下一次点击重新显示顶栏和底栏", 5_000) {
                    back.isDisplayed() && progress.isDisplayed()
                }
            }
            checkAndReopen("进入阅读")
            for (label in listOf("排版", "更多", "搜索", "名字替换", "目录", "目录识别规则", "规则操作")) {
                val panel = when (label) {
                    "目录识别规则" -> "目录"
                    "规则操作" -> "名字替换"
                    else -> label
                }
                when (panel) {
                    "排版", "目录" -> button(panel).performClick()
                    else -> {
                        compose.onNodeWithContentDescription("更多").performClick()
                        if (panel != "更多") button(panel).performClick()
                    }
                }
                val marker = when (panel) {
                    "排版" -> compose.onNodeWithText("文字")
                    "更多" -> button("搜索")
                    "搜索" -> compose.onNodeWithText("搜索正文")
                    "名字替换" -> compose.onNodeWithText("所有书籍")
                    else -> compose.onNodeWithContentDescription("目录识别规则")
                }
                compose.waitUntil("显示$panel", 5_000) { marker.isDisplayed() }
                if (label != panel) {
                    val submenu = compose.onNode(hasContentDescription(label) and isEnabled())
                    compose.waitUntil("$label 可用", 5_000) { submenu.isDisplayed() }
                    submenu.performClick()
                    val action = button(if (panel == "目录") "应用" else "导入")
                    compose.waitUntil("显示$label", 5_000) { action.isDisplayed() }
                    if (label == "规则操作") {
                        // A touch over a dialog action must close only the nested menu.
                        val cancel = button("取消").fetchSemanticsNode()
                        val pos = cancel.positionOnScreen
                        tap(pos.x + cancel.size.width / 2f, pos.y + cancel.size.height / 2f)
                        compose.waitUntil("关闭菜单并保留草稿浮窗", 5_000) {
                            !action.isDisplayed() && marker.isDisplayed()
                        }
                        submenu.performClick()
                        compose.waitUntil("重新打开规则操作", 5_000) { action.isDisplayed() }
                    }
                }
                compose.waitForIdle()
                when (label) {
                    "目录" -> tap(bounds.left + bounds.width() * .95f, bounds.exactCenterY())
                    "更多" -> tap(bounds.left + bounds.width() * .2f, bounds.exactCenterY())
                    else -> {
                        // The keyboard can move search well above its initial sheet position.
                        val surface = if (panel == "名字替换" || panel == "目录") compose.onNode(isDialog())
                            else compose.onNodeWithTag("reader-sheet-handle")
                        val edge = surface.fetchSemanticsNode().positionOnScreen.y
                        val x = when (label) {
                            "目录识别规则" -> bounds.left + bounds.width() * .95f
                            "规则操作" -> bounds.left + bounds.width() * .2f
                            else -> bounds.exactCenterX()
                        }
                        tap(x, top + (edge - top) * .3f)
                    }
                }
                checkAndReopen(label)
            }
            back.performClick()
        } finally {
            runBlocking { app.library.remove(setOf(id)) }
            source.delete()
        }
    }
}
