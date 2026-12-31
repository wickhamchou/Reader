package com.wh.reader

import android.accessibilityservice.AccessibilityServiceInfo
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderSelectionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as ReaderApplication

    @Test
    fun longPressOpensOnlyCopyAndNameReplacementAndSavesTheSelectedName() {
        val title = "渡口来信${UUID.randomUUID()}"
        val source = File(app.cacheDir, "$title.txt")
        val original = "Livia"
        val replacement = "Clara"
        source.writeText("第一章 渡口\n河边传来一声呼唤。\n$original\n她回过头，船已经靠岸。\n$title")
        val id = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        try {
            val book = compose.onNode(hasText(title) and hasClickAction())
            compose.waitUntil("书架显示导入的小说", 10_000) { book.isDisplayed() }
            book.performClick()
            val name = compose.onNodeWithText(original)
            compose.waitUntil("正文中的名字可见", 10_000) { name.isDisplayed() }

            // The paragraph spans the whole row. Hit an actual glyph, accounting for indentation.
            val layouts = mutableListOf<TextLayoutResult>()
            name.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val glyph = layouts.single().getBoundingBox(original.length / 2).center
            name.performTouchInput { longClick(glyph) }
            val reader = compose.onNodeWithTag("reader-text")
            val progress = compose.onNodeWithContentDescription("阅读进度")
            checkNativeMenu { reader.performTouchInput { click() } }
            progress.assertDoesNotExist()
            compose.onNodeWithContentDescription("退出阅读").assertDoesNotExist()
            reader.performTouchInput { click() }
            compose.waitUntil("取消选词后再次轻点显示工具栏", 5_000) { progress.isDisplayed() }
            reader.performTouchInput { click() }
            compose.waitUntil("收起工具栏", 5_000) { !progress.isDisplayed() }

            name.performTouchInput { longClick(glyph) }
            checkNativeMenu { action -> assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_CLICK)) }

            val nameField = hasSetTextAction() and hasAnyAncestor(isDialog()) and (hasText("原名") or hasText("替换名"))
            val fields = compose.onAllNodes(nameField)
            compose.waitUntil("选词后直接打开名字替换对话框", 5_000) {
                fields.fetchSemanticsNodes().size == 2
            }
            compose.onAllNodes(isDialog()).assertCountEquals(1)
            val dialog = compose.onNode(isDialog()).fetchSemanticsNode()
            val window = compose.activity.windowManager.currentWindowMetrics.bounds
            assertEquals(window.exactCenterX(), dialog.positionOnScreen.x + dialog.size.width / 2f, window.width() * .05f)
            assertEquals(window.exactCenterY(), dialog.positionOnScreen.y + dialog.size.height / 2f, window.height() * .08f)

            compose.onNodeWithText("原名").assertIsDisplayed()
            compose.onNodeWithText("替换名").assertIsDisplayed()
            val (from, to) = fields.fetchSemanticsNodes()
            assertEquals(original, from.config[SemanticsProperties.EditableText].text)
            assertEquals("", to.config[SemanticsProperties.EditableText].text)
            assertTrue("两个名字应分列左右", from.boundsInWindow.right <= to.boundsInWindow.left)
            assertEquals(from.boundsInWindow.center.y, to.boundsInWindow.center.y, 2f)
            val trash = compose.onNodeWithContentDescription("删除规则").fetchSemanticsNode().boundsInWindow
            assertTrue("删除按钮应在替换名右侧", trash.center.x > to.boundsInWindow.right)
            assertTrue("删除按钮与输入框位于同一行", trash.center.y in to.boundsInWindow.top..to.boundsInWindow.bottom)
            fun switchTo(label: String) {
                compose.onNode(hasText(label) and hasClickAction()).performClick()
                assertEquals(original, fields[0].fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            }
            switchTo("所有书籍")
            switchTo("本书")
            fields[1].performTextInput(replacement)
            compose.onNode(hasText("保存") and hasClickAction()).performClick()
            compose.waitUntil("保存后直接回到正文并显示新名字", 5_000) {
                compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() &&
                    compose.onNodeWithText(replacement).isDisplayed()
            }
            name.assertDoesNotExist()
            pressBack()
        } finally {
            runBlocking { app.library.remove(setOf(id)) }
            source.delete()
        }
    }

    private fun checkNativeMenu(interact: (AccessibilityNodeInfo) -> Unit) {
        // Android hosts the floating toolbar in a separate, non-focusable popup window.
        val automation = instrumentation.uiAutomation
        val info = checkNotNull(automation.serviceInfo)
        val previous = info.flags
        val copy = app.getString(android.R.string.copy)
        val replace = "名字替换"
        try {
            info.flags = previous or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            var buttons = emptyList<AccessibilityNodeInfo>()
            compose.waitUntil("系统选词菜单包含复制和名字替换", 5_000) {
                buttons = automation.windows.asSequence().mapNotNull { it.root }
                    .firstOrNull { it.findAccessibilityNodeInfosByText(replace).isNotEmpty() }
                    ?.let { root -> buildList { collectButtons(root, this) } }.orEmpty()
                buttons.any { it.label == replace } && buttons.any { it.label == copy }
            }
            // Extra actions, including Select all, Read aloud or an overflow button, fail this check.
            assertEquals(listOf(copy, replace).sorted(), buttons.map { it.label }.sorted())
            interact(buttons.single { it.label == replace })
            compose.waitUntil("系统选词菜单已收起", 5_000) {
                automation.windows.none { it.root?.findAccessibilityNodeInfosByText(copy)?.isNotEmpty() == true }
            }
        } finally {
            info.flags = previous
            automation.serviceInfo = info
        }
    }

    private val AccessibilityNodeInfo.label get() = (contentDescription ?: text)?.toString().orEmpty()

    private fun collectButtons(node: AccessibilityNodeInfo, buttons: MutableList<AccessibilityNodeInfo>) {
        if (node.isVisibleToUser && node.isClickable) buttons += node
        repeat(node.childCount) { index -> node.getChild(index)?.let { collectButtons(it, buttons) } }
    }
}
