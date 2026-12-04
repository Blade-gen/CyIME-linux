package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.*
import com.kingzcheung.xime.ui.settings.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w420dp-h1000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CornerVisibilitySettingsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var dark by mutableStateOf(true)
    private var width by mutableStateOf(360)
    private var appearance by mutableStateOf(false)

    private fun shot(name: String) {
        val out = System.getenv("CYIME_RENDER_OUT") ?: return
        val bounds = rule.onNodeWithTag("settings-root").fetchSemanticsNode().boundsInRoot
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { root.draw(android.graphics.Canvas(bitmap)) }
        val crop = Bitmap.createBitmap(bitmap, bounds.left.toInt(), bounds.top.toInt(),
            bounds.width.toInt(), bounds.height.toInt())
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
        crop.recycle(); bitmap.recycle()
    }

    @Test fun independentSwitchesKeepStoredValuesAndInputChoicesAcrossBothEntrances() {
        AppFonts.initialize(rule.activity)
        SettingsPreferences.setSwipeUpHintsEnabled(rule.activity, false)
        SettingsPreferences.setSwipeDownHintsEnabled(rule.activity, true)
        KeyboardInputPreferences(symbolInputMode = SymbolInputMode.LONG_PRESS, reverseSymbolSwipe = true).save(rule.activity)
        rule.setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.requiredSize(width.dp, 920.dp).testTag("settings-root")) {
                    // 12-04 角标的输入方式和显示搬进「自定义按键」：原来两处入口换成自定义按键页本身；
                    // 「主题与外观」那边只剩一行指路，开关不再出现第二份。
                    if (appearance) KeyboardAppearanceSettings()
                    else QwertySymbolEditor(onBack = {})
                }
            }
        }
        rule.onNodeWithTag("settings-search-anchor:上方角标提示").performScrollTo().assertIsOff()
        rule.onNodeWithTag("settings-search-anchor:下方角标提示").assertIsOn()
        // 页底浮着「显示键盘」按钮，performScrollTo 只把行滚到刚露出、正在按钮底下，按坐标点会点到按钮：开关一律走语义点击。
        rule.onNodeWithTag("settings-search-anchor:上方角标提示").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithTag("settings-search-anchor:下方角标提示").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithTag("settings-search-anchor:上方角标提示").assertIsOn()
        rule.onNodeWithTag("settings-search-anchor:下方角标提示").assertIsOff()
        rule.runOnIdle {
            val saved = KeyboardInputPreferences.read(rule.activity)
            assertEquals(SymbolInputMode.LONG_PRESS, saved.symbolInputMode)
            assertTrue(saved.reverseSymbolSwipe)
            assertTrue(SettingsPreferences.isSwipeUpHintsEnabled(rule.activity))
            assertFalse(SettingsPreferences.isSwipeDownHintsEnabled(rule.activity))
        }
        rule.onNodeWithTag("corner-input:SWIPE").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithTag("settings-search-anchor:上方角标提示").performScrollTo().assertIsOn()
        rule.onNodeWithTag("settings-search-anchor:下方角标提示").assertIsOff()
        rule.onNodeWithTag("settings-search-anchor:下方角标提示").performSemanticsAction(SemanticsActions.OnClick)
        for (w in listOf(320, 400)) for (isDark in listOf(true, false)) {
            rule.runOnIdle { width = w; dark = isDark }
            rule.waitForIdle()
            rule.onNodeWithTag("settings-search-anchor:上方角标提示").assertIsDisplayed()
            rule.onNodeWithTag("settings-search-anchor:下方角标提示").assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText("A á", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue(layouts.isNotEmpty())
            shot("corner-diagnostic-" + w)
            val layout = layouts.single()
            val last = layout.layoutInput.text.length - 1
            val glyph = layout.getBoundingBox(last)
            assertEquals(1, layout.lineCount)
            assertEquals(last + 1, layout.getLineEnd(0, visibleEnd = true))
            assertTrue("重音字母超出可见范围: $glyph / ${layout.size}",
                glyph.left >= 0f && glyph.right <= layout.size.width + 0.5f &&
                    glyph.top >= 0f && glyph.bottom <= layout.size.height + 0.5f)
            shot("corner-settings-$w-" + if (isDark) "dark" else "light")
        }
        rule.runOnIdle { appearance = true }
        rule.onAllNodesWithTag("settings-search-anchor:上方角标提示").assertCountEquals(0)
        rule.onNodeWithTag("theme-key-editor-jump").assertExists()
        rule.runOnIdle { appearance = false }
        rule.onNodeWithTag("settings-search-anchor:上方角标提示").performScrollTo().assertIsOn()
        rule.onNodeWithTag("settings-search-anchor:下方角标提示").assertIsOn()
        for (title in listOf("上方角标提示", "下方角标提示", "角标不透明度", "按键角标的符号和数字", "反转上下滑方向")) {
            assertEquals(title, SEARCH_TARGET_KEY_EDITOR, SettingsSearchIndex.single { it.title == title }.target)
        }
    }
}
