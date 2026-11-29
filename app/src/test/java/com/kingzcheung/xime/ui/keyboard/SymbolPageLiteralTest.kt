package com.kingzcheung.xime.ui.keyboard

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 11-30 他报：英文键盘里打开符号页，点「中」页的中文符号，上屏变成英文符号。符号页印什么上屏什么。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class SymbolPageLiteralTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun tapComma(policy: KeyboardPunctuation?): Pair<List<String>, List<String>> {
        AppFonts.initialize(rule.activity)
        val plain = mutableListOf<String>()
        val exact = mutableListOf<String>()
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalKeyboardPunctuation provides policy) {
                    SymbolKeyboardLayout(onSelect = { plain += it }, onSelectExact = { exact += it }, onBack = {}, onNumber = {},
                        backgroundColor = Color.Black, textColor = Color.White, accentColor = Color.Blue,
                        keyBgColor = Color.Gray, modifier = Modifier.size(360.dp, 260.dp))
                }
            }
        }
        val key = rule.onNodeWithTag("symbol-key:，", useUnmergedTree = true)
        key.onChildren().onFirst().assertTextEquals("，")
        key.performTouchInput { down(center); up() }
        rule.waitForIdle()
        return plain to exact
    }

    @Test fun englishKeyboardCommitsTheChineseCommaAsShown() {
        val (plain, exact) = tapComma(KeyboardPunctuation(full = false, japanese = false))
        assertEquals(emptyList<String>(), plain)
        assertEquals(listOf("，"), exact)
    }

    @Test fun chineseKeyboardKeepsItsOwnPath() {
        val (plain, exact) = tapComma(KeyboardPunctuation(full = true, japanese = false, chinese = true))
        assertEquals(listOf("，"), plain)
        assertEquals(emptyList<String>(), exact)
    }
}
