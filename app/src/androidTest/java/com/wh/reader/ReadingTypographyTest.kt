package com.wh.reader

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wh.reader.core.designsystem.HanScript
import com.wh.reader.core.designsystem.ReadingAlign
import com.wh.reader.core.designsystem.ReadingStyle
import com.wh.reader.data.datasource.NameRule
import com.wh.reader.feature.reader.ReaderParagraph
import com.wh.reader.feature.reader.ReadingTextTransform
import com.wh.reader.feature.reader.bodyStyle
import com.wh.reader.feature.reader.readingMargins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingTypographyTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun horizontalMarginsFollowResizesAndReserveTheMiddleTenth() {
        val width = mutableStateOf(300.dp)
        val style = mutableStateOf(ReadingStyle(leftMargin = 45, rightMargin = 45, topMargin = 12, bottomMargin = 20))
        compose.runOnUiThread {
            compose.activity.setContent {
                Box(Modifier.size(width.value, 180.dp).testTag("window")) {
                    Box(Modifier.fillMaxSize().readingMargins(style.value)) {
                        Box(Modifier.fillMaxSize().testTag("page"))
                    }
                }
            }
        }
        fun verify(left: Float, right: Float) {
            val window = compose.onNodeWithTag("window").fetchSemanticsNode().boundsInWindow
            val page = compose.onNodeWithTag("page").fetchSemanticsNode().boundsInWindow
            assertEquals(window.width * left, page.left - window.left, 1f)
            assertEquals(window.width * right, window.right - page.right, 1f)
            assertTrue(page.width >= window.width * .1f)
            with(compose.density) {
                assertEquals(12.dp.toPx(), page.top - window.top, 1f)
                assertEquals(20.dp.toPx(), window.bottom - page.bottom, 1f)
            }
        }
        verify(.45f, .45f)
        compose.runOnIdle { width.value = 231.dp }
        verify(.45f, .45f)
        compose.runOnIdle { style.value = style.value.copy(leftMargin = 22, rightMargin = 35) }
        verify(.22f, .35f)
    }

    @Test
    fun conversionAndOverlappingNamesPreserveOriginalOffsets() {
        val original = "风📖小明读书，明天见。"
        val display = ReadingTextTransform(
            HanScript.Traditional,
            listOf("小" to "短", "小明" to "陈先生", "陈先生" to "不应再次替换", "明天" to "再"),
        ).apply(original)
        assertEquals("風📖陳先生讀書，再見。", display.text)
        assertEquals("风📖陈先生读书，再见。", ReadingTextTransform(HanScript.Simplified).apply(display.text).text)
        assertEquals(display.text.indexOf("讀"), display.displayOffset(original.indexOf("读")))
        assertEquals(display.text.indexOf("陳"), display.displayOffset(original.indexOf("明")))
        assertEquals(display.text.indexOf("讀"), display.displayOffset(original.indexOf("明"), end = true))
        assertEquals(original.indexOf("读"), display.sourceOffset(display.text.indexOf("讀")))
        assertEquals(original.indexOf("小"), display.sourceOffset(display.text.indexOf("先")))
        assertEquals(original.indexOf("见"), display.sourceOffset(display.text.indexOf("見")))
    }

    @Test
    fun namesSelectedFromEitherScriptMatchOnceAndPreserveSearchOffsets() {
        val original = "📖陳風讀書，陳風再見。"
        val display = ReadingTextTransform(
            HanScript.Simplified,
            listOf("陈风" to "張先生", "张先生" to "不应连锁", "读书" to ""),
        ).apply(original)
        assertEquals("📖张先生，张先生再见。", display.text)
        assertEquals(display.text.indexOf("张"), display.displayOffset(original.indexOf("風")))
        assertEquals(display.text.indexOf("，"), display.displayOffset(original.indexOf("風"), end = true))
        assertEquals(display.text.lastIndexOf("张"), display.displayOffset(original.lastIndexOf("陳")))
        assertEquals(original.lastIndexOf("陳"), display.sourceOffset(display.text.lastIndexOf("先")))
        assertEquals(original.indexOf("再"), display.sourceOffset(display.text.indexOf("再")))
        assertEquals(original.length, display.sourceOffset(display.text.length))

        val rules = listOf("陳風" to "张先生")
        assertEquals("張先生", ReadingTextTransform(HanScript.Traditional, rules).apply("陈风").text)
        assertEquals("陈风", ReadingTextTransform(HanScript.Original, rules).apply("陈风").text)
    }

    @Test
    fun longestNameWinsWithSourcePriorityOnTiesAndRegexOnlySeesSource() {
        val display = ReadingTextTransform(
            HanScript.Simplified,
            listOf("陈风" to "甲", "陳風" to "乙", "陳" to "丙", "陈林" to "丁"),
            listOf(NameRule("张.", "不应命中", regex = true), NameRule("李.", "戊", regex = true)),
        ).apply("陳風、陈风、陳林、張風、李風")
        assertEquals("乙、甲、丁、张风、戊", display.text)
    }

    @Test
    fun hanJustificationFillsWrappedLinesWithoutInsertingSpaces() {
        val passage = "风吹过树梢书页随风翻动".repeat(2) + "花开"
        val style = ReadingStyle(align = ReadingAlign.Justify, chineseLayout = true).bodyStyle()
        var measured: TextLayoutResult? = null
        compose.runOnUiThread {
            compose.activity.setContent {
                BoxWithConstraints(Modifier.width(213.dp)) {
                    ReaderParagraph(AnnotatedString(passage), constraints.maxWidth, Color.Black, style, Modifier.fillMaxWidth()) {
                        measured = it
                    }
                }
            }
        }
        compose.waitForIdle()
        val layout = checkNotNull(measured)
        assertEquals(passage, layout.layoutInput.text.text)
        assertTrue(layout.lineCount > 1)
        for (i in 0 until layout.lineCount - 1) {
            assertEquals(layout.size.width.toFloat(), layout.getLineRight(i), layout.size.width * .025f)
        }
        assertTrue(layout.getLineRight(layout.lineCount - 1) < layout.size.width * .95f)
    }
}
