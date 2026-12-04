package com.kingzcheung.xime.ui.keyboard

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.annotation.Config

/**
 * 「123 和 !@# 对调」写的是「底排 123 在左、!@# 在右」。九键、笔画的两个模式键（左列底下一个、底排一个）
 * 以前写死 !@# 在左，开关打开也不变；现在和 26 键、数字页、符号页一样跟着对调。
 * mode-slot-1 = !@#，mode-slot-2 = 123。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w400dp-h800dp-xhdpi")
class T9StrokeModeSwapTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val controller = mock<T9InputController> {
        on { leftPanelState } doReturn T9InputController.LeftPanelState.IDLE
        on { firstOptions } doReturn emptyList()
        on { inputBuffer } doReturn ""
    }

    private fun showT9(swapped: Boolean) {
        AppFonts.initialize(rule.activity.application)
        val callbacks = KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {})
        rule.setContent {
            CompositionLocalProvider(LocalKeyboardInputPreferences provides KeyboardInputPreferences(swapModeKeys = swapped)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(360.dp, 260.dp)) {
                        T9KeyboardLayout({}, callbacks, KeyboardUiState(currentSchemaId = "t9_pinyin"),
                            controller, Color.DarkGray, Color.White, Color.Gray,
                            modifier = Modifier.requiredSize(360.dp, 260.dp))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun showStroke(swapped: Boolean) {
        AppFonts.initialize(rule.activity.application)
        KeysConfigHelper.loadConfig(rule.activity.application)
        rule.setContent {
            CompositionLocalProvider(LocalKeyboardInputPreferences provides KeyboardInputPreferences(swapModeKeys = swapped)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(360.dp, 260.dp)) {
                        StrokeKeyboardLayout({}, Color.DarkGray, Color.White, Color.Gray,
                            modifier = Modifier.requiredSize(360.dp, 260.dp))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun left(tag: String) = rule.onNodeWithTag(tag, true).fetchSemanticsNode().boundsInRoot.left

    @Test fun t9DefaultKeepsSymbolsOnLeft() {
        showT9(swapped = false)
        assertTrue(left("mode-slot-1") < left("mode-slot-2"))
    }

    @Test fun t9SwappedPutsNumbersOnLeft() {
        showT9(swapped = true)
        assertTrue(left("mode-slot-2") < left("mode-slot-1"))
    }

    @Test fun strokeDefaultKeepsSymbolsOnLeft() {
        showStroke(swapped = false)
        assertTrue(left("mode-slot-1") < left("mode-slot-2"))
    }

    @Test fun strokeSwappedPutsNumbersOnLeft() {
        showStroke(swapped = true)
        assertTrue(left("mode-slot-2") < left("mode-slot-1"))
    }
}
