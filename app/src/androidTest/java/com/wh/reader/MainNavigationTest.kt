package com.wh.reader

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun tab(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun assertLibrary() {
        tab("书架").assertIsSelected()
        compose.onNodeWithText("书架还是空的").assertIsDisplayed()
    }

    @Test
    fun startsInLibraryAndEmptyHistoryLinksBack() {
        assertLibrary()
        tab("阅读记录").performClick().assertIsSelected()
        compose.onNodeWithText("返回书架").assertIsDisplayed().performClick()
        assertLibrary()
    }

    @Test
    fun switchingAndReselectingTabsKeepsOneBackStepToLibrary() {
        tab("阅读记录").performClick()
        tab("设置").performClick().assertIsSelected()
        compose.onNodeWithText("跟随系统", substring = true).assertIsDisplayed()
        tab("书架").performClick()
        assertLibrary()
        tab("设置").performClick()
        tab("设置").performClick().assertIsSelected()
        pressBack()
        assertLibrary()
    }

    @Test
    fun defaultStyleEntriesPreviewWithoutCreatingBooksOrHistory() {
        assertLibrary()
        tab("设置").performClick()
        compose.waitUntil("加载默认阅读样式", 5_000) {
            compose.onAllNodes(hasText("字体与字号")).fetchSemanticsNodes().isNotEmpty()
        }
        val preview = compose.onNodeWithContentDescription("阅读样式预览")
        val entries = listOf("字体与字号" to "文字", "排版与边距" to "排版", "阅读主题" to "主题")
        for ((entry, section) in entries) {
            compose.onNodeWithText(entry).performScrollTo().performClick()
            compose.waitUntil("打开${entry}预览", 5_000) { preview.isDisplayed() }
            tab(section).assertIsSelected()
            if (section == "文字") {
                tab("排版").performClick().assertIsSelected()
                preview.assertIsDisplayed()
            }
            pressBack()
            preview.assertDoesNotExist()
            tab("设置").assertIsSelected()
        }
        tab("阅读记录").performClick()
        compose.onNodeWithText("返回书架").assertIsDisplayed().performClick()
        assertLibrary()
    }

    @Test
    fun recreationRestoresCurrentTabAndContent() {
        tab("阅读记录").performClick().assertIsSelected()
        compose.activityRule.scenario.recreate()
        tab("阅读记录").assertIsSelected()
        compose.onNodeWithText("返回书架").assertIsDisplayed()
    }
}
