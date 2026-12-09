package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.keyboard.GestureAction
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.service.CandidateState
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.CTRL_FACE_FADE_MS
import com.kingzcheung.xime.ui.keyboard.KeyboardCallbacks
import com.kingzcheung.xime.ui.keyboard.KeyboardDispatchAction
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.KeyboardLayout
import com.kingzcheung.xime.ui.keyboard.LocalKeyboardExplicitWidth
import com.kingzcheung.xime.ui.keyboard.LocalKeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.KeyboardView
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt

/**
 * 按住 !@#（Ctrl）拖到字母上：键盘上要画出从 !@# 到手指的那条线，松手线消失（用户 12-07「线又没了」）。
 * 走完整的 KeyboardView（和真机同一条路），26 键、14 键各一遍；先确认真的是那个布局，再量线段中点的像素是不是主题强调色。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h760dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CtrlDragLineTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val commands = mutableListOf<String>()

    private fun show(schema: String) {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val vm = spy(KeyboardViewModel(app))
        val callbacks = KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {},
            onGestureAction = { action, value -> if (action == GestureAction.COMMAND) commands += value })
        doReturn(mock<T9InputController>()).whenever(vm).bindT9Controller(callbacks)
        val state = mutableStateOf(CandidateState())
        rule.setContent {
            KeyboardView(vm, KeyboardUiState(currentSchemaId = schema, isDarkTheme = true, themeId = "soft_blue",
                inputSessionId = 1, keyboardHeightDp = 276), callbacks,
                modifier = Modifier.size(360.dp, 276.dp).testTag("keyboard"), candidateState = state,
                inputSessionManagedByHost = true)
        }
        rule.runOnIdle { vm.dispatch(KeyboardDispatchAction.InputSessionStarted(false, schema)) }
        rule.waitForIdle()
    }

    private fun bounds(tag: String) = rule.onNodeWithTag(tag, true).fetchSemanticsNode().boundsInRoot
    private fun exists(tag: String) = runCatching { rule.onNodeWithTag(tag, true).fetchSemanticsNode() }.isSuccess

    private fun snapshot(): Bitmap {
        val root = rule.activity.window.decorView
        val pixels = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { root.draw(Canvas(pixels)) }
        return pixels
    }

    private fun colorAt(pixels: Bitmap, point: Offset): Int {
        val node = rule.onNodeWithTag("keyboard").fetchSemanticsNode()
        val p = point + (node.boundsInWindow.topLeft - node.boundsInRoot.topLeft)
        return pixels.getPixel(p.x.roundToInt(), p.y.roundToInt())
    }

    private fun save(pixels: Bitmap, name: String) {
        val out = System.getenv("CYIME_RENDER_OUT") ?: return
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { pixels.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun dragLineShows(schema: String, layoutTag: String, name: String) {
        show(schema)
        assertTrue("$name：键盘真的是这个布局（找不到 $layoutTag 说明没切过去，测试无效）", exists(layoutTag))
        val accent = KeyboardThemes.getAccentColor("soft_blue", true).toArgb()
        val symbol = bounds("mode-slot-1")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("mode-slot-1", true).performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(2000 + CTRL_FACE_FADE_MS + 50L)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // 按满时限后 14 键拆成单字母键，C 有自己的格子。
        val letter = bounds("qwerty-key:c")
        val mid = (symbol.center + letter.center) / 2f
        assertNotEquals("$name：还没拖时中点不是线色", accent, colorAt(snapshot(), mid))
        rule.onNodeWithTag("mode-slot-1", true).performTouchInput {
            val target = letter.center - symbol.topLeft
            for (step in 1..8) moveTo(center + (target - center) * (step / 8f))
        }
        rule.waitForIdle()
        val dragging = snapshot()
        save(dragging, "$name-drag")
        assertEquals("$name：按住 !@# 拖到 C，线要画出来", Integer.toHexString(accent), Integer.toHexString(colorAt(dragging, mid)))
        rule.onNodeWithTag("mode-slot-1", true).performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf("ctrl:c"), commands)
        assertNotEquals("$name：松手线消失", accent, colorAt(snapshot(), mid))
    }

    /**
     * 用户 12-07「不知道做了什么操作以后看不到了」：切一次中英（或换方案），拖线就没了。
     * 键盘不在窗口最上面（真机上面有候选栏、悬浮层），切换时键区没挪动、没有新的布局回调，
     * 换新的 ShiftSlideTargets 里键区位置停在 Rect.Zero，线以 (0,0) 为原点画到键盘外。
     */
    @Test fun lineSurvivesChineseEnglishSwitch() {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val vm = KeyboardViewModel(app)
        var ascii by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalKeyboardExplicitWidth provides true,
                LocalKeyboardInputPreferences provides KeyboardInputPreferences(symbolKeyHoldSeconds = 1f)) {
                MaterialTheme {
                    Column(Modifier.size(360.dp, 600.dp).testTag("keyboard")) {
                        // 键盘上面留一块，像真机候选栏和悬浮层占着的地方：键区原点不是 (0,0)。
                        Spacer(Modifier.height(300.dp))
                        Box(Modifier.requiredSize(360.dp, 240.dp)) {
                            KeyboardLayout({}, vm, KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {},
                                onGestureAction = { action, value -> if (action == GestureAction.COMMAND) commands += value }),
                                KeyboardUiState(currentSchemaId = "", themeId = "soft_blue", isDarkTheme = true),
                                ascii, Modifier.requiredSize(360.dp, 240.dp))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        fun dragToC(label: String) {
            val accent = KeyboardThemes.getAccentColor("soft_blue", true).toArgb()
            val symbol = bounds("mode-slot-1")
            val letter = bounds("qwerty-key:c")
            val mid = (symbol.center + letter.center) / 2f
            rule.onNodeWithTag("mode-slot-1", true).performTouchInput {
                down(center)
                val target = letter.center - symbol.topLeft
                for (step in 1..8) moveTo(center + (target - center) * (step / 8f))
            }
            rule.waitForIdle()
            val dragging = snapshot()
            save(dragging, "switch-$label")
            assertEquals("$label：按住 !@# 拖到 C，线要画出来", Integer.toHexString(accent), Integer.toHexString(colorAt(dragging, mid)))
            rule.onNodeWithTag("mode-slot-1", true).performTouchInput { up() }
            rule.waitForIdle()
        }
        dragToC("before")
        assertEquals(listOf("ctrl:c"), commands)
        // 切到英文再切回中文：每切一次 shiftSlideTargets 换新一份。
        rule.runOnIdle { ascii = true }
        rule.waitForIdle()
        rule.runOnIdle { ascii = false }
        rule.waitForIdle()
        dragToC("after-switch")
        assertEquals("切换后拖到 C 照样发 Ctrl+C", listOf("ctrl:c", "ctrl:c"), commands)
    }

    @Test fun twentySixKeyCtrlDragDrawsLine() = dragLineShows("rime_ice", "qwerty-key:e", "26")

    @Test fun fourteenKeyCtrlDragDrawsLine() = dragLineShows("pinyin_14jian", "qwerty-key:er", "14")
}
