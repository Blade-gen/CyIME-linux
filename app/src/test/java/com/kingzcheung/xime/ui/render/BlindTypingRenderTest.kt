package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.KeyboardCallbacks
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.KeyboardLayoutScreen
import com.kingzcheung.xime.ui.keyboard.KeyboardLayoutState
import com.kingzcheung.xime.ui.keyboard.LocalKeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.rememberKeyboardInputPreferences
import com.kingzcheung.xime.ui.settings.InputExperiencePart
import com.kingzcheung.xime.ui.settings.InputExperienceSettings
import com.kingzcheung.xime.ui.settings.searchSettings
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.theme.XimeTheme
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-sw360dp-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BlindTypingRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun searchableSwitchIsOptInAndKeepsExistingLabels() {
        val app = rule.activity.application
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        assertEquals("盲打模式", searchSettings("盲打").first().title)
        SettingsPreferences.getPrefsPublic(app).edit()
            .putBoolean(KeyboardInputPreferences.UPPERCASE_KEY_LABELS_KEY, true)
            .putFloat(KeyboardInputPreferences.CORNER_HINT_OPACITY_KEY, .6f).apply()
        assertFalse(KeyboardInputPreferences.read(app).blindTyping)
        rule.setContent {
            XimeTheme(darkTheme = true, themeId = "lavender_purple") {
                InputExperienceSettings(setOf(InputExperiencePart.KEY_TEXT), "键盘上显示的字")
            }
        }
        val toggle = rule.onNodeWithTag("settings-search-anchor:盲打模式")
        toggle.assertIsOff().performClick().assertIsOn()
        assertTrue(KeyboardInputPreferences.read(app).blindTyping)
        capture("settings")
        toggle.performClick().assertIsOff()
        val restored = KeyboardInputPreferences.read(app)
        assertFalse(restored.blindTyping)
        assertTrue(restored.uppercaseKeyLabels)
        assertEquals(.6f, restored.cornerHintOpacity, .01f)
    }

    @Test fun switchingLiveHidesKeyFacesButKeepsSemanticsAndTouchTargets() {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val prefs = SettingsPreferences.getPrefsPublic(app)
        val vm = KeyboardViewModel(app)
        val controller = mock<T9InputController> {
            on { leftPanelState } doReturn T9InputController.LeftPanelState.IDLE
            on { firstOptions } doReturn emptyList()
        }
        val typed = mutableListOf<String>()
        val callbacks = KeyboardCallbacks(onKeyPress = { key, _ -> typed.add(key) }, onCandidateSelect = {})
        val layout = mutableStateOf<KeyboardLayoutState>(KeyboardLayoutState.Chinese)
        val schema = mutableStateOf("rime_ice")
        rule.setContent {
            XimeTheme(darkTheme = true, themeId = "lavender_purple") {
                CompositionLocalProvider(LocalKeyboardInputPreferences provides rememberKeyboardInputPreferences(true)) {
                    Box(Modifier.requiredSize(360.dp, 250.dp).testTag("blind-board")) {
                        KeyboardLayoutScreen(layout.value,
                            KeyboardUiState(currentSchemaId = schema.value, isAsciiMode = layout.value == KeyboardLayoutState.English,
                                themeId = "lavender_purple", isDarkTheme = true),
                            vm, callbacks, onKeyPress = { typed.add(it) },
                            modifier = Modifier.requiredSize(360.dp, 250.dp), t9Controller = controller)
                    }
                }
            }
        }
        fun check(name: String, id: String, state: KeyboardLayoutState, tag: String?, delete: String) {
            rule.runOnIdle {
                prefs.edit().putBoolean(KeyboardInputPreferences.BLIND_TYPING_KEY, false).apply()
                KeysConfigHelper.setActiveKeyboardSchema(id)
                schema.value = id
                layout.value = state
            }
            val key = if (tag == null) rule.onNodeWithText("ABC", ignoreCase = true, useUnmergedTree = true)
                else rule.onNodeWithTag(tag, true)
            val bounds = key.assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            val action = rule.onNodeWithTag(delete, true).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            val normal = capture("$name-normal")
            rule.runOnIdle { prefs.edit().putBoolean(KeyboardInputPreferences.BLIND_TYPING_KEY, true).apply() }
            val hidden = capture(name)
            assertEquals(bounds, key.assertIsDisplayed().fetchSemanticsNode().boundsInWindow)
            // 深色主题下检查真实像素。空白键面中心不再有亮字，删除图标的亮度不变。
            assertTrue("$name 字母或数字仍可见", normal.brightest(bounds) > hidden.brightest(bounds) + 50)
            assertTrue("$name 删除键不应消失", hidden.brightest(action) > 140)
            assertEquals(normal.brightest(action), hidden.brightest(action))
        }
        check("26", "rime_ice", KeyboardLayoutState.Chinese, "qwerty-key:q", "qwerty-delete-key")
        check("14", "pinyin_14jian", KeyboardLayoutState.Chinese, "qwerty-key:qw", "qwerty-delete-key")
        check("9", "t9_pinyin", KeyboardLayoutState.T9Pinyin, null, "t9-delete-key")
        rule.onNodeWithText("分词", useUnmergedTree = true).assertIsDisplayed()
        check("english", "rime_ice", KeyboardLayoutState.English, "qwerty-key:q", "qwerty-delete-key")
        check("number", "rime_ice", KeyboardLayoutState.Number, "number-digit:2", "number-delete-key")
        rule.onNodeWithText("2", useUnmergedTree = true).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(listOf("2"), typed)
    }

    private fun Bitmap.brightest(r: Rect): Int {
        var max = 0
        for (y in (r.top + r.height * .2f).toInt() until (r.bottom - r.height * .2f).toInt()) {
            for (x in (r.left + r.width * .2f).toInt() until (r.right - r.width * .2f).toInt()) {
                max = maxOf(max, Color.green(getPixel(x, y)))
            }
        }
        return max
    }

    private fun capture(name: String): Bitmap {
        val root = rule.activity.window.decorView
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { root.draw(Canvas(image)) }
        System.getenv("CYIME_RENDER_OUT")?.let { dir ->
            val cropped = if (name == "settings") image else {
                val r = rule.onNodeWithTag("blind-board", true).fetchSemanticsNode().boundsInWindow
                Bitmap.createBitmap(image, r.left.roundToInt(), r.top.roundToInt(), r.width.roundToInt(), r.height.roundToInt())
            }
            File(dir).mkdirs()
            File(dir, "blind-$name.png").outputStream().use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return image
    }
}
