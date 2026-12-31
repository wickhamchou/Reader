package com.wh.reader

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wh.reader.feature.reader.Adjustment
import com.wh.reader.feature.reader.AutoScrollControls
import com.wh.reader.feature.reader.AutoScrollState
import com.wh.reader.feature.reader.LayoutPreview
import com.wh.reader.feature.reader.LocalStylePreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderHapticsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun onlyUserChangesTickAndAButtonPressGivesOneClick() {
        val events = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events.add(hapticFeedbackType)
            }
        }
        val preview = LayoutPreview()
        val percent = mutableIntStateOf(60)
        compose.runOnUiThread {
            val auto = AutoScrollState((compose.activity.application as ReaderApplication).settings)
            auto.start()
            auto.pause()
            compose.activity.setContent {
                CompositionLocalProvider(LocalHapticFeedback provides recorder, LocalStylePreview provides preview) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Column {
                            Adjustment(R.string.reading_image_alpha, "${percent.intValue}%", percent.intValue, 0..100) {
                                percent.intValue = it
                            }
                        }
                        AutoScrollControls(auto)
                    }
                }
            }
        }
        val slider = compose.onNodeWithContentDescription("图片透明度")
        for (value in listOf(60.2f, 60.6f, 61.1f, 62f, 61f)) {
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        }
        compose.runOnIdle { percent.intValue = 20 }
        compose.waitForIdle()
        assertEquals(List(3) { HapticFeedbackType.SegmentTick }, events)
        compose.onNodeWithText("停止滚屏").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(List(3) { HapticFeedbackType.SegmentTick } + HapticFeedbackType.VirtualKey, events)
    }
}
