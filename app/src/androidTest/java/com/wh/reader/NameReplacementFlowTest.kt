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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NameReplacementFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun changingNamesInMarkdownPersistsWithoutEditingSource() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReaderApplication
        val title = "江边的故事${UUID.randomUUID()}"
        val source = File(app.cacheDir, "$title.md")
        val content = "# 第一章 渡口\n\n清晨，**阿明**沿着小路走向渡口。\n\n$title"
        source.writeText(content)
        val id = runBlocking { app.library.importBook(Uri.fromFile(source)) }
        fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())
        fun open(sentence: String) {
            compose.waitUntil("显示书架", 10_000) { button(title).isDisplayed() }
            button(title).performClick()
            compose.waitUntil("显示正文", 10_000) { compose.onNodeWithText(sentence).isDisplayed() }
        }
        try {
            val original = "清晨，阿明沿着小路走向渡口。"
            val changed = original.replace("阿明", "陈先生")
            open(original)
            compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
            compose.onNodeWithContentDescription("更多").performClick()
            button("名字替换").performClick()
            val from = compose.onNode(hasSetTextAction() and hasText("原名"))
            val to = compose.onNode(hasSetTextAction() and hasText("替换名"))
            compose.waitUntil("菜单收起并直接显示一条空白规则", 5_000) {
                !button("搜索").isDisplayed() && from.isDisplayed() && to.isDisplayed()
            }
            from.performTextReplacement("阿明")
            to.performTextReplacement("陈先生")
            button("保存").performClick()
            compose.waitUntil("保存后回到正文且新名字立即可见", 5_000) {
                !button("保存").isDisplayed() && compose.onNodeWithText(changed).isDisplayed() &&
                    compose.runOnUiThread { compose.activity.hasWindowFocus() }
            }
            pressBack()
            open(changed)
            val document = runBlocking { app.library.openBook(id).document }
            assertEquals("陈先生", runBlocking { app.library.loadNames(document).first.single().to })
            assertEquals(content, source.readText())
            assertEquals(original, runBlocking { document.read(0).text.lines()[1] })
            pressBack()
        } finally {
            runBlocking { app.library.remove(setOf(id)) }
            source.delete()
        }
    }
}
