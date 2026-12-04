package com.kingzcheung.xime.ui.render

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.*
import com.kingzcheung.xime.ui.settings.CandidateWeightSetting
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "zh-rCN-w400dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CandidateWeightTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun layout(word: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(word, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun save(name: String) {
        val dir = System.getenv("CYIME_RENDER_OUT") ?: return
        val rect = rule.onNodeWithTag("weight-sample").fetchSemanticsNode().boundsInWindow
        rule.runOnIdle {
            val view = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            File(dir, "weight-$name.png").outputStream().use {
                Bitmap.createBitmap(bmp, rect.left.toInt(), rect.top.toInt(), rect.width.toInt(), rect.height.toInt())
                    .compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test fun changingWeightKeepsSelectionColorTouchAndWrapping() {
        val words = mutableStateOf(listOf("提一个小建议", "提一个", "体质", "体制"))
        val focus = mutableIntStateOf(0)
        val dark = mutableStateOf(false)
        var picked = -1
        rule.setContent {
            XimeTheme(darkTheme = dark.value) {
                val bg = if (dark.value) Color(0xff202124) else Color(0xffe3eaf6)
                val text = if (dark.value) Color(0xffe0e0e0) else Color(0xff454545)
                val selected = if (dark.value) Color.White else Color.Black
                Column(Modifier.width(344.dp).background(androidx.compose.material3.MaterialTheme.colorScheme.surface)
                    .testTag("weight-sample")) {
                    CandidateWeightSetting()
                    FixedCandidateStrip(candidates = words.value, comments = emptyList(),
                        visuals = CandidateBarVisuals(bg, text, Color.Transparent, selected, selected),
                        callbacks = CandidateBarCallbacks(onCandidateSelect = { picked = it }),
                        fontSize = 19.sp, highlightIndex = focus.intValue,
                        modifier = Modifier.fillMaxWidth().height(44.dp).background(bg))
                }
            }
        }
        val first = words.value[0]
        val next = words.value[1]
        val toggle = rule.onNodeWithText("突出显示选中词")
        assertTrue(SettingsPreferences.emphasizeSelectedCandidate(rule.activity))
        assertEquals(FontWeight.Medium, layout(first).layoutInput.style.fontWeight)
        assertEquals(FontWeight.Normal, layout(next).layoutInput.style.fontWeight)
        assertEquals(Color.Black, layout(first).layoutInput.style.color)
        assertEquals(1, layout("关闭后只用底色标出选中词").lineCount)
        save("on")
        toggle.performClick()
        rule.waitForIdle()
        assertFalse(SettingsPreferences.emphasizeSelectedCandidate(rule.activity))
        assertEquals(FontWeight.Normal, layout(first).layoutInput.style.fontWeight)
        assertEquals(layout(next).layoutInput.style.color, layout(first).layoutInput.style.color)
        assertEquals(FontWeight.Normal, layout(next).layoutInput.style.fontWeight)
        rule.onNodeWithText(first).assertIsSelected()
        save("off")
        rule.runOnIdle { focus.intValue = 1; dark.value = true }
        assertEquals(FontWeight.Normal, layout(next).layoutInput.style.fontWeight)
        rule.onNodeWithText(next).assertIsSelected().performClick()
        rule.runOnIdle { assertEquals(1, picked) }
        assertEquals(layout(first).layoutInput.style.color, layout(next).layoutInput.style.color)
        save("dark")
        toggle.performClick()
        assertEquals(FontWeight.Medium, layout(next).layoutInput.style.fontWeight)
        assertEquals(FontWeight.Normal, layout(first).layoutInput.style.fontWeight)
        val long = "我已经把客户发来的两个新版本和旧版的词库重新核对过了"
        rule.runOnIdle { focus.intValue = 0; words.value = listOf(long) }
        repeat(2) {
            assertEquals(2, layout(long).lineCount)
            assertFalse(layout(long).hasVisualOverflow)
            save("long-$it")
            toggle.performClick()
        }
    }
}
