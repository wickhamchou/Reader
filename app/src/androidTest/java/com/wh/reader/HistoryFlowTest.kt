package com.wh.reader

import android.net.Uri
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun historyReturnsToSavedPassageAndRemovingRecordStillAllowsShelfResume() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReaderApplication
        val title = "行记${UUID.randomUUID()}"
        val source = File(app.cacheDir, "$title.txt")
        source.writeText(buildString {
            repeat(300) { appendLine("行至第${it}站，听见远处的汽笛。") }
            append(title)
        })
        val id = try {
            runBlocking { app.library.importBook(Uri.fromFile(source)) }
        } finally {
            source.delete()
        }
        try {
            val book = compose.onNode(hasText(title) and hasClickAction())
            val history = compose.onNode(hasText("阅读记录") and hasClickAction())
            val passage = compose.onNodeWithText("行至第90站", substring = true)
            compose.waitUntil("显示新书", 5_000) { book.isDisplayed() }
            book.performClick()
            val list = compose.onNodeWithTag("reader-text")
            compose.waitUntil("进入正文", 5_000) { list.isDisplayed() }
            list.performScrollToIndex(90)
            compose.waitUntil("定位段落", 5_000) { passage.isDisplayed() }
            pressBack()
            history.performClick().assertIsSelected()
            fun visits(count: Int) = runBlocking {
                withTimeout(5_000) {
                    app.library.history.first { rows ->
                        val matches = rows.filter { it.book.id == id }
                        matches.size == count && matches.all { it.closed }
                    }.filter { it.book.id == id }
                }
            }
            val first = visits(1).single()
            val removeFirst = compose.onNodeWithTag("history-remove-${first.id}")
            compose.waitUntil("显示最近阅读记录", 5_000) { removeFirst.isDisplayed() }
            book.performClick()
            compose.waitUntil("从记录恢复段落", 5_000) { passage.isDisplayed() }
            pressBack()
            history.assertIsSelected()
            val (latest, earlier) = visits(2)
            assertEquals(first.book.progress, earlier.book.progress, 0f)
            assertEquals(first.book.progress, latest.openedProgress, 0f)
            val removeLatest = compose.onNodeWithTag("history-remove-${latest.id}")
            compose.waitUntil("同书第二次阅读", 5_000) { removeLatest.isDisplayed() }
            val saved = runBlocking { app.library.openBook(id).progress }
            assertTrue(checkNotNull(saved).progress > 0)
            removeLatest.performClick()
            compose.onNodeWithText("删除记录").performClick()
            assertEquals(first.id, visits(1).single().id)
            compose.waitUntil("仅移除新记录", 5_000) { !removeLatest.isDisplayed() && removeFirst.isDisplayed() }
            removeFirst.performClick()
            compose.onNodeWithText("删除记录").performClick()
            compose.waitUntil("移除记录", 5_000) { !removeFirst.isDisplayed() }
            runBlocking {
                assertTrue(app.library.history.first().none { it.book.id == id })
                assertEquals(saved, app.library.openBook(id).progress)
            }
            compose.onNode(hasText("书架") and hasClickAction()).performClick()
            compose.waitUntil("书架仍有该书", 5_000) { book.isDisplayed() }
            book.performClick()
            compose.waitUntil("从书架恢复段落", 5_000) { passage.isDisplayed() }
            pressBack()
        } finally {
            runBlocking { app.library.remove(setOf(id)) }
        }
    }
}
