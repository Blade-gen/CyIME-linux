package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.service.InputUIState
import com.kingzcheung.xime.service.VoiceKeyboardContainer
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.keyboard.*
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import java.util.concurrent.CopyOnWriteArrayList
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w440dp-h700dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MouseGlideInputTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val commits = CopyOnWriteArrayList<String>()
    // 交给后台解码之前同步调用。只检查异步提交列表会漏掉稍后才完成的误提交。
    private var releasedTraces = 0
    private val board get() = rule.onNodeWithTag("letters")

    private fun show(english: Boolean = false, enabled: Boolean = true, host: VoiceKeyboardContainer? = null) {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.reload(app)
        AppFonts.initialize(app)
        val vm = KeyboardViewModel(app)
        val prefs = KeyboardInputPreferences(glideTyping = enabled, chineseGlideTyping = enabled)
        val callbacks = KeyboardCallbacks(onKeyPress = { key, _ -> commits += "key:$key" },
            onCandidateSelect = {}, onCommitText = { commits += "literal:$it" },
            glide = GlideCallbacks(onGlidePreviewHold = { releasedTraces++; null },
                onGlideCode = { code, _, _ -> commits += "code:$code" },
                onGlideWord = { words, _ -> commits += "word:${words.first().word}" }))
        val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalKeyboardInputPreferences provides prefs, LocalKeyboardExplicitWidth provides true) {
                MaterialTheme {
                    KeyboardLayout({ commits += "key:$it" }, vm, callbacks,
                        KeyboardUiState(currentSchemaId = "rime_ice", isAsciiMode = english), english,
                        Modifier.requiredSize(400.dp, 260.dp).testTag("letters"))
                }
            }
        }
        if (host == null) rule.setContent(content) else rule.runOnUiThread {
            host.addView(ComposeView(rule.activity).apply { setContent(content) })
            rule.activity.setContentView(host)
        }
        rule.waitForIdle()
    }

    private fun path(word: String): List<Offset> {
        val origin = board.fetchSemanticsNode().boundsInRoot.topLeft
        return word.map { rule.onNodeWithTag("qwerty-key:$it", true).fetchSemanticsNode().boundsInRoot.center - origin }
    }

    @Test fun primaryDragAfterSlowStartProducesOneChineseCodeOnlyOnRelease() {
        show()
        val points = path("nihao")
        board.performMouseInput {
            moveTo(points.first())
            press()
            moveTo(points.first() + Offset(4f, 0f), 50)
            advanceEventTime(320)
            points.drop(1).forEach { moveTo(it, 50) }
        }
        rule.runOnIdle { assertEquals(emptyList<String>(), commits.toList()) }
        System.getenv("CYIME_RENDER_OUT")?.let { dir ->
            val root = rule.activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            rule.runOnIdle { root.draw(android.graphics.Canvas(image)) }
            val bounds = board.fetchSemanticsNode().boundsInWindow
            File(dir, "mouse-glide.png").outputStream().use {
                Bitmap.createBitmap(image, bounds.left.toInt(), bounds.top.toInt(),
                    bounds.width.toInt(), bounds.height.toInt()).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        board.performMouseInput { release() }
        rule.waitUntil(5000) { commits.isNotEmpty() }
        assertEquals(1, releasedTraces)
        assertEquals(listOf("code:nihao"), commits.toList())
    }

    @Test fun hoverClickAndEnglishDragStaySeparate() {
        show(english = true)
        val points = path("hello")
        board.performMouseInput {
            points.forEach { moveTo(it, 50) }
            moveTo(points.first())
            press()
            moveTo(points.first() + Offset(4f, 0f))
            release()
        }
        rule.runOnIdle { assertEquals(listOf("key:h"), commits.toList()) }
        board.performMouseInput {
            moveTo(points.first())
            press()
            points.drop(1).forEach { moveTo(it, 50) }
            release()
        }
        rule.waitUntil(5000) { commits.size > 1 }
        assertEquals(listOf("key:h", "word:hello"), commits.toList())
    }

    @Test fun cancellationCannotCommitAndNextDragStillWorks() {
        show()
        val points = path("nihao")
        board.performMouseInput {
            moveTo(points.first()); press(); moveTo(points[1]); cancel()
        }
        rule.runOnIdle { assertEquals(emptyList<String>(), commits.toList()) }
        assertEquals(0, releasedTraces)
        board.performMouseInput {
            moveTo(points.first()); press()
            points.drop(1).forEach { moveTo(it, 50) }
            release()
        }
        rule.waitUntil(5000) { commits.isNotEmpty() }
        assertEquals(listOf("code:nihao"), commits.toList())
    }

    @Test fun addingAnotherMouseButtonCancelsTheDrag() {
        show()
        val points = path("nihao")
        board.performMouseInput {
            moveTo(points.first()); press(); moveTo(points[1])
            press(MouseButton.Secondary); moveTo(points[2]); release(MouseButton.Secondary); release()
        }
        rule.runOnIdle { assertEquals(emptyList<String>(), commits.toList()) }
        assertEquals(0, releasedTraces)
    }

    @Test fun stationaryChordCannotSubmitAPartialWord() {
        // performMouseInput 直接注入 Compose 根，绕过输入法窗口。复现原地按右键要从窗口分发。
        val host = VoiceKeyboardContainer(rule.activity, { InputUIState() }, {}, {}, {}, {}, {}, { false }, {})
        show(host = host)
        val location = IntArray(2)
        rule.runOnIdle { host.getLocationInWindow(location) }
        val origin = board.fetchSemanticsNode().boundsInWindow.topLeft -
            Offset(location[0].toFloat(), location[1].toFloat())
        val points = path("nihao").map { it + origin }
        val left = MotionEvent.BUTTON_PRIMARY
        val both = left or MotionEvent.BUTTON_SECONDARY
        rule.runOnIdle {
            var time = android.os.SystemClock.uptimeMillis()
            var start = time
            fun send(action: Int, index: Int, buttons: Int) {
                if (action == MotionEvent.ACTION_DOWN) start = time
                val props = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
                val coords = MotionEvent.PointerCoords().apply {
                    x = points[index].x; y = points[index].y
                    pressure = if (buttons == 0) 0f else 1f
                }
                val event = MotionEvent.obtain(start, time, action, 1, arrayOf(props), arrayOf(coords),
                    0, buttons, 1f, 1f, 1, 0, InputDevice.SOURCE_MOUSE, 0)
                try {
                    if (action == MotionEvent.ACTION_BUTTON_PRESS) host.dispatchGenericMotionEvent(event)
                    else {
                        val handled = host.dispatchTouchEvent(event)
                        if (action == MotionEvent.ACTION_DOWN) check(handled) {
                            "Mouse down outside host ${host.width}x${host.height}: $event"
                        }
                    }
                } finally { event.recycle() }
                time += 50
            }
            for (action in listOf(MotionEvent.ACTION_MOVE, MotionEvent.ACTION_BUTTON_PRESS)) {
                send(MotionEvent.ACTION_DOWN, 0, left)
                send(MotionEvent.ACTION_MOVE, 1, left)
                send(action, 1, both)
                send(MotionEvent.ACTION_MOVE, 1, left)
                send(MotionEvent.ACTION_UP, 1, 0)
                assertEquals(0, releasedTraces)
            }
            send(MotionEvent.ACTION_DOWN, 0, left)
            for (i in 1..4) send(MotionEvent.ACTION_MOVE, i, left)
            send(MotionEvent.ACTION_UP, 4, 0)
            assertEquals("Host path $points, commits $commits", 1, releasedTraces)
        }
        rule.waitUntil(5000) { commits.isNotEmpty() }
        assertEquals(1, releasedTraces)
        assertEquals(listOf("code:nihao"), commits.toList())
    }

    @Test fun rightClickDragLeavesTheLongPressMenuInControl() {
        show()
        val points = path("ni")
        board.performMouseInput {
            moveTo(points.first()); press(MouseButton.Secondary)
            moveTo(points.last(), 50); release(MouseButton.Secondary)
        }
        rule.runOnIdle {
            assertEquals(0, releasedTraces)
            assertEquals(1, commits.size)
            org.junit.Assert.assertFalse(commits.single().startsWith("code:"))
        }
    }

    @Test fun mouseDoesNotBypassDisabledChineseGlide() {
        show(enabled = false)
        val points = path("nihao")
        board.performMouseInput {
            moveTo(points.first()); press()
            points.drop(1).forEach { moveTo(it, 50) }
            release()
        }
        rule.runOnIdle { assertEquals(0, releasedTraces) }
    }
}
