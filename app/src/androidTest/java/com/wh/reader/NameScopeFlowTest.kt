package com.wh.reader

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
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
import com.wh.reader.data.datasource.NameRule
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NameScopeFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun cancelDiscardsBothDraftsAndBookNamesOverrideSharedNamesOnlyInThatBook() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReaderApplication
        val library = app.library
        val token = UUID.randomUUID().toString()
        val name = "阿${token.take(8)}"
        val first = File(app.cacheDir, "春日$token.txt")
        val second = File(app.cacheDir, "夏日$token.txt")
        val imported = mutableSetOf<Long>()
        val fields = compose.onAllNodes(hasSetTextAction())
        fun sentence(who: String) = "清晨，${who}沿河而行。"
        fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())
        fun awaitText(who: String) {
            compose.waitUntil("正文显示：${sentence(who)}", 10_000) {
                fields.fetchSemanticsNodes().isEmpty() && compose.onNodeWithText(sentence(who)).isDisplayed() &&
                    compose.runOnUiThread { compose.activity.hasWindowFocus() }
            }
        }
        fun open(file: File, who: String) {
            val book = button(file.nameWithoutExtension)
            compose.waitUntil("书籍显示在书架", 10_000) { book.isDisplayed() }
            book.performClick()
            awaitText(who)
        }
        fun fillBlankRule(replacement: String) {
            compose.waitUntil("当前范围默认显示一条空白规则", 5_000) {
                val nodes = fields.fetchSemanticsNodes()
                nodes.size == 2 && nodes.all { it.config[SemanticsProperties.EditableText].text.isEmpty() }
            }
            fields[0].performTextReplacement(name)
            fields[1].performTextReplacement(replacement)
        }
        fun editBothScopes(action: String) {
            val more = compose.onNodeWithContentDescription("更多")
            if (!more.isDisplayed()) compose.onNodeWithTag("reader-text").performTouchInput { click(center) }
            more.performClick()
            button("名字替换").performClick()
            fillBlankRule("江南")
            button("所有书籍").performClick()
            fillBlankRule("江北")
            button(action).performClick()
        }
        try {
            for (file in listOf(first, second)) {
                file.writeText("${sentence(name)}\n${file.nameWithoutExtension}")
                imported += runBlocking { library.importBook(Uri.fromFile(file)) }
            }
            val document = runBlocking { library.openBook(imported.first()).document }
            val original = runBlocking { library.loadNames(document).second }
            try {
                runBlocking { library.saveNames(document, globalRules = emptyList()) }
                open(first, name)
                editBothScopes("取消")
                awaitText(name)
                assertEquals(emptyList<NameRule>() to emptyList<NameRule>(), runBlocking { library.loadNames(document) })
                editBothScopes("保存")
                awaitText("江南")
                pressBack()
                open(second, "江北")
                pressBack()
            } finally {
                runBlocking { library.saveNames(document, globalRules = original) }
            }
        } finally {
            runBlocking { library.remove(imported) }
            first.delete()
            second.delete()
        }
    }
}
