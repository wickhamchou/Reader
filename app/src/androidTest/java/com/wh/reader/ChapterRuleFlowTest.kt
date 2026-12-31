package com.wh.reader

import android.net.Uri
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
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChapterRuleFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun previewDoesNotChangeTheBookUntilAppliedAndAutomaticModeCanBeRestored() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReaderApplication
        val title = "目录${UUID.randomUUID()}"
        val source = File(app.cacheDir, "$title.txt")
        source.writeText("第一章 旅程\n地点：码头\n在岸边停船。\n地点：车站\n在站台等车。\n$title")
        val id = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        fun persisted() = runBlocking { app.library.openBook(id).document.chapters().last().map { it.title } }
        fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())
        fun awaitPreview(count: Int) = compose.waitUntil("预览 $count 个章节", 10_000) {
            compose.onAllNodes(hasText("识别到 $count 个章节")).fetchSemanticsNodes().isNotEmpty()
        }
        fun apply() {
            button("应用").performClick()
            compose.waitUntil("保存规则并关闭对话框", 5_000) {
                compose.onAllNodes(hasText("应用")).fetchSemanticsNodes().isEmpty()
            }
        }
        try {
            compose.waitUntil("书籍显示在书架", 10_000) { button(title).isDisplayed() }
            button(title).performClick()
            val reader = compose.onNodeWithTag("reader-text")
            compose.waitUntil("显示正文", 10_000) { reader.isDisplayed() }
            reader.performTouchInput { click(center) }
            button("目录").performClick()
            compose.waitUntil("自动目录已载入", 5_000) { button("第一章 旅程").isDisplayed() }
            val edit = compose.onNodeWithContentDescription("目录识别规则")
            edit.performClick()
            awaitPreview(1)
            button("自定义").performClick()
            compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("^地点：")
            awaitPreview(2)
            assertEquals(listOf("第一章 旅程"), persisted())
            apply()
            assertEquals(listOf("地点：码头", "地点：车站"), persisted())
            edit.performClick()
            button("自动").performClick()
            awaitPreview(1)
            apply()
            assertEquals(listOf("第一章 旅程"), persisted())
            compose.onNodeWithText("关闭").performClick()
            compose.waitForIdle()
            pressBack()
        } finally {
            runBlocking { app.library.remove(setOf(id)) }
            source.delete()
        }
    }
}
