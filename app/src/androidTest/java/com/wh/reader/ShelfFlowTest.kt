package com.wh.reader

import android.net.Uri
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShelfFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReaderApplication

    @Test
    fun newShelvesSupportSwipingAndRemovingAShelfPreservesItsBook() {
        val token = UUID.randomUUID().toString().take(7)
        val left = "甲$token"
        val right = "乙$token"
        val title = "书$token"
        val file = File(app.cacheDir, "$title.txt").apply { writeText("小城的冬日。$token") }
        val id = try {
            runBlocking { app.library.importBook(Uri.fromFile(file)) }
        } finally {
            file.delete()
        }
        fun tab(name: String) = compose.onNode(hasText(name) and hasClickAction())
        fun create(name: String) {
            compose.onNodeWithContentDescription("新建书架").performClick()
            compose.onNode(hasSetTextAction()).performTextInput(name)
            tab("保存").performClick()
            compose.waitUntil("跳到新书架", 5_000) { tab(name).isDisplayed() }
            compose.waitForIdle()
            tab(name).assertIsSelected()
            compose.waitUntil("新书架为空", 5_000) { compose.onNodeWithText("这个书架还没有书").isDisplayed() }
        }
        try {
            compose.waitUntil("导入书籍", 5_000) { tab(title).isDisplayed() }
            create(left)
            create(right)
            tab(left).performScrollTo().performClick()
            compose.waitForIdle()
            tab(left).assertIsSelected()
            compose.onNodeWithTag("shelf-pager").performTouchInput { swipeLeft() }
            compose.waitForIdle()
            tab(right).assertIsSelected()
            tab("全部").performScrollTo().performClick()
            compose.waitUntil("返回全部", 5_000) { tab(title).isDisplayed() }
            tab(title).performTouchInput { longClick(center) }
            compose.onNodeWithContentDescription("所属书架").performClick()
            tab(right).performScrollTo().performClick()
            tab("保存").performClick()
            compose.waitUntil("分配完成", 5_000) {
                compose.onNodeWithContentDescription("新建书架").isDisplayed()
            }
            tab(right).performScrollTo().performClick()
            compose.waitForIdle()
            tab(right).assertIsSelected()
            // The pager may keep the same book composed in the off-screen "All" tab.
            val target = runBlocking {
                app.shelves.shelves.first().single { it.shelf.name == right }.shelf.id
            }
            val assigned = compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag("shelf-books-$target")))
            compose.waitUntil("分架显示新书", 5_000) { assigned.isDisplayed() }
            compose.onNodeWithContentDescription("管理当前书架").performClick()
            tab("删除书架").performClick()
            tab("删除书架").performClick()
            compose.waitUntil("书架移除", 5_000) { !tab(right).isDisplayed() }
            runBlocking {
                assertTrue(app.shelves.shelves.first().none { it.shelf.name == right })
                assertEquals(title, app.library.openBook(id).title)
            }
        } finally {
            runBlocking {
                app.shelves.shelves.first().filter { it.shelf.name in setOf(left, right) }
                    .forEach { app.shelves.remove(it.shelf.id) }
                app.library.remove(setOf(id))
            }
        }
    }
}
